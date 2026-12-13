package com.lavacontrol.order;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.Peso;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.ZonaNegocio;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Órdenes: creación y máquina de estados (spec §8, §9 y §10).
 *
 * <ul>
 *   <li><strong>Creación transaccional:</strong> valida el rol y el cliente,
 *       resuelve el snapshot del catálogo <strong>una sola vez</strong> (índice
 *       por id, sin consultas por línea), calcula con
 *       {@link CalculadoraOrden} —nunca acepta precios ni totales del
 *       llamador—, genera el folio con el UPSERT de §8, inserta la orden en
 *       {@code RECIBIDA} y sus ítems, y escribe {@code ORDEN_CREADA}. Todo en
 *       una sola transacción: si un ítem o la auditoría fallan, no queda orden
 *       huérfana ni folio consumido.</li>
 *   <li><strong>Estados:</strong> cada transición pasa por
 *       {@link EstadoOrden#exigirTransicion}, con las guardas cargadas de la
 *       base, y escribe {@code ORDEN_ESTADO} con antes/después en la misma
 *       transacción. El UPDATE es optimista: exige la {@code version} leída y,
 *       si otra transacción la cambió, responde {@link ConflictoException}
 *       (HTTP 409 en la capa web futura).</li>
 * </ul>
 *
 * <p>Las lecturas y escrituras de clientes y catálogo pasan por los
 * servicios de esos módulos, nunca por sus repositorios internos. En Fase 1
 * el anticipo es 0 y el saldo es igual al total (spec §1).</p>
 */
@Service
public class OrdenService {

	static final String ENTIDAD = "ORDEN";

	/** Formato {@code LAV-AAAA-000001} (spec §8). */
	private static final String PREFIJO_FOLIO = "LAV";

	private final OrdenRepository ordenes;
	private final CatalogoService catalogo;
	private final ClienteService clientes;
	private final AuditoriaService auditoria;
	private final Reloj reloj;

	public OrdenService(OrdenRepository ordenes, CatalogoService catalogo,
			ClienteService clientes, AuditoriaService auditoria, Reloj reloj) {
		this.ordenes = Objects.requireNonNull(ordenes, "el repositorio no puede ser nulo");
		this.catalogo = Objects.requireNonNull(catalogo, "el catálogo no puede ser nulo");
		this.clientes = Objects.requireNonNull(clientes, "el servicio de clientes no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
	}

	// ------------------------------------------------------------- lecturas

	/**
	 * La orden por folio con sus ítems. Solo operador y administrador: Soporte
	 * no ve órdenes (spec §12).
	 */
	public Orden porFolio(String folio, Usuario actor) {
		exigirOperadorOAdministrador(actor, "consultar órdenes");
		return ordenes.porFolio(recortar(folio))
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));
	}

	// ----------------------------------------------------------- escrituras

	/**
	 * Alta de la orden (spec §8 y §7): operador o administrador, y sobre un
	 * <strong>cliente activo</strong> (spec §5.5).
	 *
	 * <p>El folio se genera <strong>dentro</strong> de la transacción: el año
	 * sale del {@link Reloj} en {@link ZonaNegocio#ZONA} y el UPSERT de
	 * {@code secuencia_folio} asigna el número; el {@code UNIQUE} de
	 * {@code orden.folio} es la garantía final y ningún folio cancelado se
	 * reutiliza porque la secuencia no retrocede.</p>
	 *
	 * @return el folio asignado, por ejemplo {@code LAV-2026-000001}
	 */
	@Transactional
	public String crear(long clienteId, List<LineaSolicitada> lineas,
			LocalDate fechaEntregaEstimada, String notas, Usuario actor) {
		exigirOperadorOAdministrador(actor, "capturar órdenes");
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		Cliente cliente = clientes.porId(clienteId);
		if (!cliente.activo()) {
			throw new ReglaNegocioException(
					"El cliente está desactivado y no puede recibir órdenes nuevas.");
		}

		// Resolución del snapshot del catálogo (cargado una sola vez e
		// indexado por id) + validación de la línea como dato a persistir;
		// todo antes de tocar la secuencia del folio.
		IndiceCatalogo indice = IndiceCatalogo.de(catalogo.todos());
		List<LineaResuelta> resueltas = new ArrayList<>(lineas.size());
		List<LineaOrden> calculables = new ArrayList<>(lineas.size());
		for (int i = 0; i < lineas.size(); i++) {
			LineaSolicitada solicitada = Objects.requireNonNull(lineas.get(i),
					"la orden no puede contener líneas nulas");
			validarLineaPersistida(solicitada, i + 1);
			Servicio servicio = indice.servicio(solicitada.servicioId());
			VarianteServicio variante = indice.variante(solicitada.varianteId());
			LineaOrden calculable = new LineaOrden(servicio, variante, solicitada.cantidad(),
					new Peso(solicitada.pesoGramos()), solicitada.montoCentavos());
			calculables.add(calculable);
			resueltas.add(new LineaResuelta(solicitada, servicio, calculable));
		}

		// El servidor calcula: aquí es donde viven las reglas de §7.1.
		OrdenCalculada calculada = CalculadoraOrden.calcular(calculables);

		Instant ahora = reloj.ahora();
		int anio = LocalDate.ofInstant(ahora, ZonaNegocio.ZONA).getYear();
		int numero = ordenes.siguienteNumeroDeFolio(anio);
		String folio = PREFIJO_FOLIO + "-" + anio + "-" + String.format("%06d", numero);

		Orden orden = new Orden(0, folio, clienteId, EstadoOrden.RECIBIDA, ahora, ahora,
				fechaEntregaEstimada, calculada.subtotal(), Dinero.CERO, Dinero.CERO,
				calculada.iva(), calculada.total(), Dinero.CERO, calculada.total(),
				actor.id(), 0, textoONulo(notas), List.of());
		long ordenId = ordenes.insertar(orden);

		for (int i = 0; i < resueltas.size(); i++) {
			LineaResuelta resuelta = resueltas.get(i);
			LineaCalculada calculadaLinea = calculada.lineas().get(i);
			ordenes.insertarItem(new OrdenItem(0, ordenId, i + 1,
					resuelta.solicitada().servicioId(), resuelta.solicitada().varianteId(),
					recortar(resuelta.solicitada().descripcion()),
					resuelta.solicitada().cantidad(),
					new Peso(resuelta.solicitada().pesoGramos()),
					calculadaLinea.pesoFacturable(), resuelta.solicitada().cargas(),
					precioUnitario(resuelta), resuelta.calculable().multiplicador(),
					calculadaLinea.subtotal(), calculadaLinea.iva(),
					autorizadoPor(resuelta.servicio(), actor),
					textoONulo(resuelta.solicitada().observaciones())));
		}

		auditoria.registrar(ENTIDAD, folio, "ORDEN_CREADA", actor.id(), null, mapaOrden(orden));
		return folio;
	}

	/**
	 * Transición de estado (spec §9): valida el rol del actor al inicio, luego
	 * la máquina pura —tabla, roles y guardas—, persiste el cambio con
	 * bloqueo optimista y audita {@code ORDEN_ESTADO} con antes/después; en la
	 * cancelación, el motivo viaja en {@code despues}. Toda la operación es
	 * una sola transacción.
	 *
	 * @return la orden ya con su nuevo estado
	 * @throws ConflictoException si la versión de la orden cambió entre la
	 *                            lectura y la escritura (HTTP 409 en la capa
	 *                            web futura)
	 */
	@Transactional
	public Orden cambiarEstado(String folio, EstadoOrden destino, String motivo, Usuario actor) {
		Objects.requireNonNull(destino, "el estado destino no puede ser nulo");
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		exigirOperadorOAdministrador(actor, "cambiar el estado de una orden");
		String limpio = recortar(folio);
		Orden orden = ordenes.porFolio(limpio)
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));

		GuardasOrden guardas = new GuardasOrden(
				ordenes.lineasPendientesDeAutorizacion(orden.id()),
				!orden.items().isEmpty(),
				orden.saldo().centavos());
		orden.estado().exigirTransicion(destino, actor.rol(), recortar(motivo), guardas);

		int filas = ordenes.actualizarEstado(orden.id(), destino, reloj.ahora().toEpochMilli(),
				orden.version());
		if (filas != 1) {
			throw new ConflictoException(
					"La orden cambió mientras se actualizaba: vuelva a intentarlo.");
		}

		Map<String, Object> antes = new LinkedHashMap<>();
		antes.put("estado", orden.estado().name());
		Map<String, Object> despues = new LinkedHashMap<>();
		despues.put("estado", destino.name());
		if (destino == EstadoOrden.CANCELADA) {
			despues.put("motivo", recortar(motivo));
		}
		auditoria.registrar(ENTIDAD, orden.folio(), "ORDEN_ESTADO", actor.id(), antes, despues);

		return ordenes.porFolio(limpio).orElseThrow();
	}

	// ------------------------------------------------------------ validación

	/**
	 * Lista blanca: capturan, consultan y cambian estados de órdenes solo
	 * operador y administrador (§14 y §12). El enum además exige
	 * administrador para cancelar y reprocesar.
	 */
	private static void exigirOperadorOAdministrador(Usuario actor, String accion) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.OPERADOR && actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccesoDenegadoException(
					"Solo el operador y el administrador pueden " + accion + ".");
		}
	}

	/**
	 * Reglas de la línea como dato a persistir (spec §4: los {@code CHECK} de
	 * la base son la última red, la validación principal es del dominio). El
	 * resto de las reglas —cantidad, peso en piezas, monto de costura,
	 * precios— las aplica {@link CalculadoraOrden}.
	 */
	private static void validarLineaPersistida(LineaSolicitada linea, int posicion) {
		if (linea.pesoGramos() < 0) {
			throw new ReglaNegocioException(
					"El peso de la línea " + posicion + " no puede ser negativo.");
		}
		if (linea.cargas() <= 0) {
			throw new ReglaNegocioException(
					"Las cargas de la línea " + posicion + " deben ser mayores que cero.");
		}
		if (linea.descripcion() == null || linea.descripcion().isBlank()) {
			throw new ReglaNegocioException(
					"La línea " + posicion + " requiere una descripción.");
		}
	}

	// --------------------------------------------------------------- apoyo

	/**
	 * {@code precio_unitario_centavos} del snapshot del ítem:
	 * <ul>
	 *   <li>en {@code PRECIO_VARIABLE}, el monto capturado por el operador;</li>
	 *   <li>en servicios con tramos (planchado), 0: el precio lo pone la
	 *       tabla y el subtotal prorrateado guardado es el que manda;</li>
	 *   <li>en los demás, el precio de la variante —en {@code POR_KG} es el
	 *       precio por kilo—.</li>
	 * </ul>
	 */
	private static Dinero precioUnitario(LineaResuelta resuelta) {
		if (resuelta.servicio().tipo() == TipoCalculo.PRECIO_VARIABLE) {
			return new Dinero(resuelta.solicitada().montoCentavos());
		}
		if (!resuelta.servicio().tramos().isEmpty()) {
			return Dinero.CERO;
		}
		return new Dinero(resuelta.calculable().variante().precioCentavos());
	}

	/**
	 * {@code autorizado_por} (spec §10 y ADR-051): solo las líneas cuyo
	 * servicio requiere autorización quedan en {@code NULL}; las demás quedan
	 * firmadas por el actor que creó la orden. Así la guarda de
	 * {@code EN_PROCESO} no depende de cambios futuros del catálogo.
	 */
	private static Long autorizadoPor(Servicio servicio, Usuario actor) {
		return servicio.requiereAutorizacion() ? null : actor.id();
	}

	private static Map<String, Object> mapaOrden(Orden orden) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("folio", orden.folio());
		datos.put("cliente_id", orden.clienteId());
		datos.put("estado", orden.estado().name());
		datos.put("subtotal_centavos", orden.subtotal().centavos());
		datos.put("iva_centavos", orden.iva().centavos());
		datos.put("total_centavos", orden.total().centavos());
		datos.put("saldo_centavos", orden.saldo().centavos());
		return datos;
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	private static String textoONulo(String valor) {
		String limpio = recortar(valor);
		return limpio.isEmpty() ? null : limpio;
	}

	/** Una línea con su snapshot ya resuelto del catálogo. */
	private record LineaResuelta(LineaSolicitada solicitada, Servicio servicio,
			LineaOrden calculable) {
	}

	/**
	 * Catálogo cargado una sola vez e indexado por id de servicio y de
	 * variante (L4): la resolución de las líneas no vuelve a consultar la
	 * base.
	 */
	private record IndiceCatalogo(Map<Long, Servicio> servicios,
			Map<Long, VarianteServicio> variantes) {

		static IndiceCatalogo de(List<Servicio> servicios) {
			Map<Long, Servicio> porId = new LinkedHashMap<>();
			Map<Long, VarianteServicio> variantesPorId = new LinkedHashMap<>();
			for (Servicio servicio : servicios) {
				porId.put(servicio.id(), servicio);
				for (VarianteServicio variante : servicio.variantes()) {
					variantesPorId.put(variante.id(), variante);
				}
			}
			return new IndiceCatalogo(Map.copyOf(porId), Map.copyOf(variantesPorId));
		}

		Servicio servicio(long id) {
			Servicio servicio = servicios.get(id);
			if (servicio == null) {
				throw new NoEncontradoException("Servicio no encontrado.");
			}
			return servicio;
		}

		VarianteServicio variante(Long id) {
			if (id == null) {
				return null;
			}
			VarianteServicio variante = variantes.get(id);
			if (variante == null) {
				throw new NoEncontradoException("Variante no encontrada.");
			}
			return variante;
		}

	}

}
