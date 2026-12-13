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
import com.lavacontrol.shared.LavaBusinessProperties;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.Peso;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.ZonaNegocio;
import com.lavacontrol.ticket.ColaImpresion;
import com.lavacontrol.ticket.TicketCopy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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

	private static final Logger BITACORA = LoggerFactory.getLogger(OrdenService.class);

	/** Formato {@code LAV-AAAA-000001} (spec §8). */
	private static final String PREFIJO_FOLIO = "LAV";

	/** Filas máximas de la pantalla de búsqueda: lista sin paginación (§14). */
	private static final int LIMITE_BUSQUEDA = 50;

	private final OrdenRepository ordenes;
	private final CatalogoService catalogo;
	private final ClienteService clientes;
	private final AuditoriaService auditoria;
	private final Reloj reloj;
	private final LavaBusinessProperties configuracion;
	private final ColaImpresion tickets;
	private final TransactionTemplate transaccion;

	public OrdenService(OrdenRepository ordenes, CatalogoService catalogo,
			ClienteService clientes, AuditoriaService auditoria, Reloj reloj,
			LavaBusinessProperties configuracion, ColaImpresion tickets,
			PlatformTransactionManager gestor) {
		this.ordenes = Objects.requireNonNull(ordenes, "el repositorio no puede ser nulo");
		this.catalogo = Objects.requireNonNull(catalogo, "el catálogo no puede ser nulo");
		this.clientes = Objects.requireNonNull(clientes, "el servicio de clientes no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
		this.configuracion = Objects.requireNonNull(configuracion,
				"la configuración no puede ser nula");
		this.tickets = Objects.requireNonNull(tickets, "la cola de tickets no puede ser nula");
		Objects.requireNonNull(gestor, "el gestor de transacciones no puede ser nulo");
		// Transacción explícita (no @Transactional) en los flujos que encolan
		// tickets: la cola se procesa DESPUÉS del commit, y un hook de
		// transacción no puede abrir una transacción nueva sin incurrir en el
		// candado de la única conexión del pool (spec §11.4).
		this.transaccion = new TransactionTemplate(gestor);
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

	/**
	 * Búsqueda para la pantalla de Órdenes (spec §14): folio exacto, texto de
	 * cliente o teléfono —normalizado y literal, igual que la búsqueda de
	 * clientes (ADR-048)—, estado y fecha de creación, todos opcionales. Más
	 * recientes primero, hasta {@value #LIMITE_BUSQUEDA} resultados, con el
	 * cliente y el aviso de costura pendiente de cada uno ya resueltos (spec
	 * §10). Solo operador y administrador.
	 */
	public List<OrdenEnLista> buscar(String folio, String consulta, String estado,
			LocalDate fecha, Usuario actor) {
		exigirOperadorOAdministrador(actor, "buscar órdenes");
		String limpio = recortar(consulta);
		EstadoOrden estadoBuscado = parsearEstado(estado);
		Long creadoDesde = null;
		Long creadoHasta = null;
		if (fecha != null) {
			// El filtro es por día de negocio: se convierte a los límites en
			// milisegundos UTC con LA MISMA zona que usan las pantallas para
			// mostrar las fechas (LavaBusinessProperties.zona()), nunca la del
			// sistema.
			creadoDesde = fecha.atStartOfDay(configuracion.zona()).toInstant().toEpochMilli();
			creadoHasta = fecha.plusDays(1).atStartOfDay(configuracion.zona()).toInstant()
				.toEpochMilli();
		}
		return ordenes.buscar(recortar(folio), ClienteService.normalizarNombre(limpio),
				ClienteService.soloDigitos(limpio), estadoBuscado, creadoDesde, creadoHasta,
				LIMITE_BUSQUEDA);
	}

	/** Si la orden tiene líneas de costura pendientes de autorización (§10). */
	public boolean costuraPendiente(Orden orden) {
		return ordenes.lineasPendientesDeAutorizacion(orden.id());
	}

	/**
	 * Vista previa de la captura (spec §7): resuelve el snapshot del catálogo
	 * y las reglas de las líneas con <strong>exactamente</strong> la misma
	 * resolución que hará {@link #crear}, y calcula con
	 * {@link CalculadoraOrden} sin escribir nada. Así lo agregado en pantalla
	 * siempre puede guardarse.
	 */
	public OrdenCalculada previsualizar(List<LineaSolicitada> lineas) {
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		return calcular(resolver(lineas));
	}

	private static EstadoOrden parsearEstado(String estado) {
		String limpio = recortar(estado);
		if (limpio.isEmpty()) {
			return null;
		}
		try {
			return EstadoOrden.valueOf(limpio);
		}
		catch (IllegalArgumentException ex) {
			throw new ReglaNegocioException("Estado de orden no reconocido: " + limpio + ".");
		}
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
	 * reutiliza porque la secuencia no retrocede. La transacción es
	 * explícita ({@link TransactionTemplate}) para poder encolar los tickets
	 * dentro de ella y procesarlos <strong>después</strong> del commit
	 * (spec §11.4); por lo mismo este método <strong>no</strong> debe
	 * invocarse con otra transacción abierta, o la cola se procesaría antes
	 * de confirmar.</p>
	 *
	 * @return el folio asignado, por ejemplo {@code LAV-2026-000001}
	 */
	public String crear(long clienteId, List<LineaSolicitada> lineas,
			LocalDate fechaEntregaEstimada, String notas, Usuario actor) {
		String folio = transaccion.execute(
				s -> altaDeOrden(clienteId, lineas, fechaEntregaEstimada, notas, actor));
		// La orden ya quedó confirmada: la cola se drena después del commit.
		procesarTickets();
		return folio;
	}

	/** El cuerpo transaccional del alta: aquí todo se revierte junto (§8). */
	private String altaDeOrden(long clienteId, List<LineaSolicitada> lineas,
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
		// todo antes de tocar la secuencia del folio. Es la misma resolución
		// que usa la vista previa de la captura y la edición.
		List<LineaResuelta> resueltas = resolver(lineas);
		// El servidor calcula: aquí es donde viven las reglas de §7.1.
		OrdenCalculada calculada = calcular(resueltas);

		Instant ahora = reloj.ahora();
		int anio = LocalDate.ofInstant(ahora, ZonaNegocio.ZONA).getYear();
		int numero = ordenes.siguienteNumeroDeFolio(anio);
		String folio = PREFIJO_FOLIO + "-" + anio + "-" + String.format("%06d", numero);

		Orden orden = new Orden(0, folio, clienteId, EstadoOrden.RECIBIDA, ahora, ahora,
				fechaEntregaEstimada, calculada.subtotal(), Dinero.CERO, Dinero.CERO,
				calculada.iva(), calculada.total(), Dinero.CERO, calculada.total(),
				actor.id(), 0, textoONulo(notas), List.of());
		long ordenId = ordenes.insertar(orden);

		for (OrdenItem item : aItems(ordenId, resueltas, calculada, actor, Map.of())) {
			ordenes.insertarItem(item);
		}

		auditoria.registrar(ENTIDAD, folio, "ORDEN_CREADA", actor.id(), null, mapaOrden(orden));

		// §11.4: sin costura pendiente se encolan las tres copias en ESTA
		// misma transacción; con costura, no se imprime un precio que todavía
		// puede cambiar y se encola al autorizar la última línea.
		if (resueltas.stream().noneMatch(resuelta -> resuelta.servicio().requiereAutorizacion())) {
			tickets.encolar(ordenId, actor.id());
		}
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

	/**
	 * Edita las líneas de una orden (spec §14): solo operador o administrador
	 * y solo mientras esté en {@code RECIBIDA}; en cualquier otro estado se
	 * rechaza como regla (422). Usa la misma resolución y el mismo cálculo que
	 * el alta —incluida la regla de venta y el cliente activo—, reemplaza los
	 * ítems completos en la misma transacción y actualiza totales con bloqueo
	 * optimista. Folio, cliente y estado no cambian.
	 *
	 * <p>Las líneas cuyo servicio requiere autorización vuelven a quedar con
	 * {@code autorizado_por = NULL} y las demás se firman con el actor
	 * (ADR-051): una nota corregida se vuelve a pasar por la cola (§10).</p>
	 *
	 * <p><strong>Tickets (§11.4):</strong> al terminar, si ya no quedan
	 * líneas pendientes de autorización, se encolan las tres copias dentro
	 * de la misma transacción —idempotente: {@code ux_ticket_original} no
	 * deja duplicar originales— y se procesan después del commit, igual que
	 * en el alta y en la autorización. Un ticket ya impreso no se reemplaza:
	 * la vía para reflejar cambios es la reimpresión. La transacción es
	 * explícita ({@link TransactionTemplate}) y este método <strong>no</strong>
	 * debe invocarse con otra transacción abierta, o la cola se procesaría
	 * antes de confirmar.</p>
	 *
	 * @return la orden ya actualizada
	 * @throws ConflictoException si la versión cambió entre leer y escribir
	 *                            (HTTP 409)
	 */
	public Orden editar(String folio, List<LineaSolicitada> lineas, Usuario actor) {
		Orden editada = transaccion.execute(s -> editarDeOrden(folio, lineas, actor));
		// La edición ya quedó confirmada: la cola se drena después del commit.
		procesarTickets();
		return editada;
	}

	/** El cuerpo transaccional de la edición: aquí todo se revierte junto. */
	private Orden editarDeOrden(String folio, List<LineaSolicitada> lineas, Usuario actor) {
		exigirOperadorOAdministrador(actor, "editar órdenes");
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		Orden orden = ordenes.porFolio(recortar(folio))
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));
		if (orden.estado() != EstadoOrden.RECIBIDA) {
			throw new ReglaNegocioException("Solo se editan órdenes en estado RECIBIDA: la orden "
					+ orden.folio() + " está en " + orden.estado().name() + ".");
		}
		if (!clientes.porId(orden.clienteId()).activo()) {
			throw new ReglaNegocioException(
					"El cliente está desactivado: la orden no se puede editar.");
		}

		List<LineaResuelta> resueltas = resolver(lineas);
		OrdenCalculada calculada = calcular(resueltas);

		// Procedencia de las firmas: con la versión previa, las líneas que no
		// cambian conservan su autorizado_por (ADR-051).
		Map<Integer, OrdenItem> previos = new LinkedHashMap<>();
		for (OrdenItem previo : orden.items()) {
			previos.put(previo.linea(), previo);
		}
		Map<String, Object> antes = mapaEdicion(orden.subtotal(), orden.iva(), orden.total(),
				orden.saldo(), orden.items());

		// Los ítems se reemplazan completos; si algo falla después, todo se
		// revoca en la misma transacción (los ítems viejos vuelven).
		ordenes.borrarItems(orden.id());
		List<OrdenItem> nuevos = aItems(orden.id(), resueltas, calculada, actor, previos);
		for (OrdenItem item : nuevos) {
			ordenes.insertarItem(item);
		}

		int filas = ordenes.actualizarTotales(orden.id(), calculada.subtotal(),
				calculada.iva(), calculada.total(), calculada.total(),
				reloj.ahora().toEpochMilli(), orden.version());
		if (filas != 1) {
			throw new ConflictoException(
					"La orden cambió mientras se actualizaba: vuelva a intentarlo.");
		}

		Map<String, Object> despues = mapaEdicion(calculada.subtotal(), calculada.iva(),
				calculada.total(), calculada.total(), nuevos);
		auditoria.registrar(ENTIDAD, orden.folio(), "ORDEN_EDITADA", actor.id(), antes, despues);

		// §11.4 (H-1): si al terminar no quedan líneas pendientes de
		// autorización, la orden ya puede imprimir sus tres copias. Es
		// idempotente: si los originales ya existían, el índice no deja
		// duplicarlos.
		if (!ordenes.lineasPendientesDeAutorizacion(orden.id())) {
			tickets.encolar(orden.id(), actor.id());
		}

		return ordenes.porFolio(orden.folio()).orElseThrow();
	}

	// --------------------------------------- cola de autorizaciones (§10)

	/** Filas máximas de la cola: lista sin paginación, más antiguas primero. */
	private static final int LIMITE_PENDIENTES = 100;

	/**
	 * Líneas de costura pendientes de autorización, de más antigua a más
	 * reciente (spec §10, UX §5.6), de órdenes todavía en {@code RECIBIDA} y
	 * con tope de {@value #LIMITE_PENDIENTES}. Solo administrador: la cola
	 * también está protegida por el filtro de {@code SecurityConfig}.
	 */
	public List<LineaPendiente> pendientesDeAutorizacion(Usuario actor) {
		exigirAdministrador(actor, "ver la cola de autorizaciones");
		return ordenes.pendientesDeAutorizacion(LIMITE_PENDIENTES);
	}

	/**
	 * Autoriza una línea de costura (spec §10): solo administrador y solo en
	 * una orden {@code RECIBIDA}. Se identifica por folio y número de línea
	 * —nunca se expone el id interno—; firma la línea con el actor y el monto
	 * no cambia, constancia que deja {@code COSTURA_AUTORIZADA}. Si al firmar
	 * queda sin pendientes, se encolan las tres copias en la misma
	 * transacción (§11.4) y se procesan después del commit; la transacción es
	 * explícita ({@link TransactionTemplate}) y este método <strong>no</strong>
	 * debe invocarse con otra transacción abierta, o la cola se procesaría
	 * antes de confirmar.
	 */
	public void autorizarCostura(String folio, int linea, Usuario actor) {
		transaccion.execute(s -> {
			autorizarLineaDeCostura(folio, linea, actor);
			return null;
		});
		procesarTickets();
	}

	/** El cuerpo transaccional de la autorización (§10 y §11.4). */
	private void autorizarLineaDeCostura(String folio, int linea, Usuario actor) {
		exigirAdministrador(actor, "autorizar costuras");
		Orden orden = ordenPorFolio(folio);
		OrdenItem item = itemPendiente(orden, linea);
		exigirColaOperable(orden);

		int filas = ordenes.autorizarLinea(item.id(), actor.id());
		if (filas != 1) {
			throw new ConflictoException(
					"La línea cambió mientras se actualizaba: vuelva a intentarlo.");
		}
		auditoria.registrar(ENTIDAD, orden.folio(), "COSTURA_AUTORIZADA", actor.id(),
				mapaCostura(item), mapaCostura(item));

		// Última línea firmada: la orden ya puede imprimir. Si todavía queda
		// un pendiente, no se encola nada (§11.4).
		if (!ordenes.lineasPendientesDeAutorizacion(orden.id())) {
			tickets.encolar(orden.id(), actor.id());
		}
	}

	/**
	 * Reimpresión de una copia (spec §11.4 y plan §5.8): operador o
	 * administrador —Soporte queda fuera por el matcher de {@code
	 * /ordenes/**}—; crea un trabajo nuevo referenciado al último de esa
	 * copia, nunca toca los originales, audita {@code TICKET_REIMPRESO} y
	 * procesa después del commit. Sin copia elegible la regla responde 422
	 * con el motivo.
	 */
	public void reimprimirTicket(String folio, TicketCopy copia, Usuario actor) {
		exigirOperadorOAdministrador(actor, "reimprimir tickets");
		Objects.requireNonNull(copia, "la copia no puede ser nula");
		Orden orden = ordenPorFolio(folio);
		tickets.reimprimir(orden.id(), folio, copia, actor.id());
		procesarTickets();
	}

	/**
	 * Drena la cola después del commit (spec §11.4). La orden ya está
	 * confirmada: un fallo inesperado de la cola solo se registra y los
	 * trabajos quedan {@code PENDIENTE} para el siguiente drenaje —la
	 * impresión nunca decide si la orden se guarda—.
	 */
	private void procesarTickets() {
		try {
			tickets.procesarPendientes();
		}
		catch (RuntimeException ex) {
			BITACORA.error("No se pudo procesar la cola de tickets", ex);
		}
	}

	/**
	 * Rechaza una línea de costura (spec §10): solo administrador, motivo
	 * obligatorio y orden {@code RECIBIDA}. La línea <strong>no</strong> se
	 * borra ni se firma: sigue pendiente hasta que la operadora la corrija
	 * editando la orden; el motivo vive en {@code COSTURA_RECHAZADA} (en esta
	 * fase no hay columna para él).
	 */
	@Transactional
	public void rechazarCostura(String folio, int linea, String motivo, Usuario actor) {
		exigirAdministrador(actor, "rechazar costuras");
		Orden orden = ordenPorFolio(folio);
		OrdenItem item = itemPendiente(orden, linea);
		exigirColaOperable(orden);
		String limpio = recortar(motivo);
		if (limpio.isEmpty()) {
			throw new ReglaNegocioException("El rechazo requiere un motivo.");
		}

		Map<String, Object> despues = new LinkedHashMap<>(mapaCostura(item));
		despues.put("motivo", limpio);
		auditoria.registrar(ENTIDAD, orden.folio(), "COSTURA_RECHAZADA", actor.id(),
				mapaCostura(item), despues);
	}

	private Orden ordenPorFolio(String folio) {
		return ordenes.porFolio(recortar(folio))
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));
	}

	/** La línea por su número dentro de la orden, todavía pendiente. */
	private static OrdenItem itemPendiente(Orden orden, int linea) {
		OrdenItem item = orden.items().stream()
			.filter(candidata -> candidata.linea() == linea)
			.findFirst()
			.orElseThrow(() -> new NoEncontradoException("Línea no encontrada."));
		if (item.autorizadoPor() != null) {
			throw new ReglaNegocioException("La línea ya no está pendiente de autorización.");
		}
		return item;
	}

	/** La cola solo opera antes de que la orden salga de RECIBIDA (§10). */
	private static void exigirColaOperable(Orden orden) {
		if (orden.estado() != EstadoOrden.RECIBIDA) {
			throw new ReglaNegocioException(
					"La cola de autorizaciones solo opera sobre órdenes en RECIBIDA: la orden "
							+ orden.folio() + " está en " + orden.estado().name() + ".");
		}
	}

	private static void exigirAdministrador(Usuario actor, String accion) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccesoDenegadoException("Solo el administrador puede " + accion + ".");
		}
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
	 * Resuelve el snapshot del catálogo para las líneas: carga el catálogo una
	 * sola vez, lo indexa por id, valida la línea como dato a persistir y la
	 * regla de venta (ADR-046). Es el camino único de resolución de
	 * {@link #crear} y {@link #previsualizar}, para que la vista previa no
	 * pueda diferir del guardado.
	 */
	private List<LineaResuelta> resolver(List<LineaSolicitada> lineas) {
		IndiceCatalogo indice = IndiceCatalogo.de(catalogo.todos());
		List<LineaResuelta> resueltas = new ArrayList<>(lineas.size());
		for (int i = 0; i < lineas.size(); i++) {
			LineaSolicitada solicitada = Objects.requireNonNull(lineas.get(i),
					"la orden no puede contener líneas nulas");
			validarLineaPersistida(solicitada, i + 1);
			Servicio servicio = indice.servicio(solicitada.servicioId());
			// Un borrador o un servicio inactivo no se cobra aunque el
			// navegador lo mande.
			if (!servicio.vendible()) {
				throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
						+ "\" no está disponible para vender.");
			}
			VarianteServicio variante = indice.variante(solicitada.varianteId());
			resueltas.add(new LineaResuelta(solicitada, servicio,
					new LineaOrden(servicio, variante, solicitada.cantidad(),
							new Peso(solicitada.pesoGramos()), solicitada.montoCentavos())));
		}
		return resueltas;
	}

	/** El cálculo puro de las líneas ya resueltas (spec §7.1). */
	private static OrdenCalculada calcular(List<LineaResuelta> resueltas) {
		return CalculadoraOrden.calcular(
				resueltas.stream().map(LineaResuelta::calculable).toList());
	}

	/**
	 * Los ítems listos para insertar: snapshot de la línea, subtotal e IVA
	 * calculados y firma de autorización. Es el mismo camino para el alta —
	 * sin versión previa ({@code previos} vacío)— y para la edición.
	 */
	private static List<OrdenItem> aItems(long ordenId, List<LineaResuelta> resueltas,
			OrdenCalculada calculada, Usuario actor, Map<Integer, OrdenItem> previos) {
		List<OrdenItem> items = new ArrayList<>(resueltas.size());
		for (int i = 0; i < resueltas.size(); i++) {
			LineaResuelta resuelta = resueltas.get(i);
			LineaCalculada calculadaLinea = calculada.lineas().get(i);
			items.add(new OrdenItem(0, ordenId, i + 1,
					resuelta.solicitada().servicioId(), resuelta.solicitada().varianteId(),
					recortar(resuelta.solicitada().descripcion()),
					resuelta.solicitada().cantidad(),
					new Peso(resuelta.solicitada().pesoGramos()),
					calculadaLinea.pesoFacturable(), resuelta.solicitada().cargas(),
					precioUnitario(resuelta), resuelta.calculable().multiplicador(),
					calculadaLinea.subtotal(), calculadaLinea.iva(),
					autorizadoPor(resuelta, previos.get(i + 1), actor),
					textoONulo(resuelta.solicitada().observaciones())));
		}
		return items;
	}

	/**
	 * Firma de autorización de la línea (ADR-051 y procedencia, subcorte 3B):
	 * las líneas que requieren autorización <strong>siempre</strong> vuelven a
	 * {@code NULL} —vuelven a la cola—; las demás conservan su
	 * {@code autorizado_por} original cuando la línea coincide en posición,
	 * servicio y variante con la versión previa, y las nuevas se firman con
	 * quien crea o edita.
	 */
	private static Long autorizadoPor(LineaResuelta resuelta, OrdenItem previo,
			Usuario actor) {
		if (resuelta.servicio().requiereAutorizacion()) {
			return null;
		}
		if (previo != null
				&& previo.servicioId() == resuelta.solicitada().servicioId()
				&& Objects.equals(previo.varianteId(), resuelta.solicitada().varianteId())) {
			return previo.autorizadoPor();
		}
		return actor.id();
	}

	/**
	 * Reglas de la línea como dato a persistir (spec §4: los {@code CHECK} de
	 * la base son la última red, la validación principal es del dominio). El
	 * resto de las reglas —cantidad, peso en piezas, monto de costura,
	 * precios— las aplica {@link CalculadoraOrden}.
	 */
	private static void validarLineaPersistida(LineaSolicitada linea, int posicion) {
		// Una línea sin servicio no es recurso inexistente: es una línea
		// malformada y se rechaza como regla (422), nunca como 404.
		if (linea.servicioId() <= 0) {
			throw new ReglaNegocioException(
					"La línea " + posicion + " debe indicar un servicio.");
		}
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

	/**
	 * Antes/después de {@code ORDEN_EDITADA} (spec §13): los totales y un
	 * resumen por línea —posición, servicio, variante, cantidad, peso, monto
	 * persistido, subtotal y firma— para poder comparar qué cambió.
	 */
	private static Map<String, Object> mapaEdicion(Dinero subtotal, Dinero iva, Dinero total,
			Dinero saldo, List<OrdenItem> items) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("subtotal_centavos", subtotal.centavos());
		datos.put("iva_centavos", iva.centavos());
		datos.put("total_centavos", total.centavos());
		datos.put("saldo_centavos", saldo.centavos());
		List<Map<String, Object>> lineas = new ArrayList<>(items.size());
		for (OrdenItem item : items) {
			Map<String, Object> linea = new LinkedHashMap<>();
			linea.put("linea", item.linea());
			linea.put("servicio_id", item.servicioId());
			linea.put("variante_id", item.varianteId());
			linea.put("cantidad", item.cantidad());
			linea.put("peso_gramos", item.peso().gramos());
			linea.put("monto_centavos", item.precioUnitario().centavos());
			linea.put("subtotal_centavos", item.subtotal().centavos());
			linea.put("autorizado_por", item.autorizadoPor());
			lineas.add(linea);
		}
		datos.put("lineas", lineas);
		return datos;
	}

	/** El resumen de la línea de costura para antes/después (spec §10). */
	private static Map<String, Object> mapaCostura(OrdenItem item) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("linea", item.linea());
		datos.put("descripcion", item.descripcion());
		datos.put("monto_centavos", item.precioUnitario().centavos());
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
