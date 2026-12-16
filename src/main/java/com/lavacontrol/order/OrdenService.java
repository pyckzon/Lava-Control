package com.lavacontrol.order;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.JsonCanonico;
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
import com.lavacontrol.shared.LavaDomicilioProperties;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

	/** Código semilla del lavado express (V2), con el que se detecta (ADR-057). */
	public static final String CODIGO_EXPRESS = "EXPRESS";

	/**
	 * Motivo de rechazo de la entrega hoy sin express (ADR-057): lo lanza el
	 * dominio en crear y editar y lo pinta la web junto al campo de fecha.
	 */
	public static final String ENTREGA_HOY_SIN_EXPRESS =
			"La entrega hoy solo aplica si la orden incluye lavado express. "
					+ "Elija otro día de entrega.";

	private final OrdenRepository ordenes;
	private final CatalogoService catalogo;
	private final ClienteService clientes;
	private final AuditoriaService auditoria;
	private final Reloj reloj;
	private final LavaBusinessProperties configuracion;
	private final LavaDomicilioProperties configuracionDomicilio;
	private final ColaImpresion tickets;
	private final PagoRepository pagos;
	private final TransactionTemplate transaccion;

	public OrdenService(OrdenRepository ordenes, CatalogoService catalogo,
			ClienteService clientes, AuditoriaService auditoria, Reloj reloj,
			LavaBusinessProperties configuracion, LavaDomicilioProperties configuracionDomicilio,
			ColaImpresion tickets, PagoRepository pagos, PlatformTransactionManager gestor) {
		this.ordenes = Objects.requireNonNull(ordenes, "el repositorio no puede ser nulo");
		this.catalogo = Objects.requireNonNull(catalogo, "el catálogo no puede ser nulo");
		this.clientes = Objects.requireNonNull(clientes, "el servicio de clientes no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
		this.configuracion = Objects.requireNonNull(configuracion,
				"la configuración no puede ser nula");
		this.configuracionDomicilio = Objects.requireNonNull(configuracionDomicilio,
				"la configuración de domicilio no puede ser nula");
		this.tickets = Objects.requireNonNull(tickets, "la cola de tickets no puede ser nula");
		this.pagos = Objects.requireNonNull(pagos, "el repositorio de pagos no puede ser nulo");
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
			LocalDate fecha, boolean secadoPendiente, boolean costuraPendiente,
			Usuario actor) {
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
				secadoPendiente, costuraPendiente, LIMITE_BUSQUEDA).stream()
			.map(fila -> {
				var cargo = cargoAlmacenamiento(fila.orden());
				return fila.conAlmacenamiento(cargo.dias(), cargo.centavos());
			})
			.toList();
	}

	/** Conteos y alertas del Panel del día (Tanda B). */
	public record ConteosPanel(int ordenesHoy, int recibidasHoy, int enProcesoHoy,
			int listasHoy, int secadosPorPesar, int costurasPorAutorizar,
			int ticketsProblematicos, String primerFolioTicketProblematico,
			int pagadasHoy, int pendientesPagoHoy) {
	}

	/**
	 * Números del Panel del día: órdenes de hoy (fecha del negocio) por
	 * estado en una consulta agregada, pendientes de trabajo (costuras en
	 * cola y secados por pesar) y órdenes con tickets fallidos o
	 * desactualizados con el folio de la primera para enlazar su detalle.
	 */
	public ConteosPanel conteosPanel(Usuario actor) {
		exigirOperadorOAdministrador(actor, "ver el Panel");
		LocalDate hoy = hoy();
		long desde = hoy.atStartOfDay(configuracion.zona()).toInstant().toEpochMilli();
		long hasta = hoy.plusDays(1).atStartOfDay(configuracion.zona()).toInstant()
			.toEpochMilli();
		OrdenRepository.Conteos conteos = ordenes.conteosPanel(desde, hasta);
		var problematicos = tickets.problemas();
		return new ConteosPanel(conteos.ordenesHoy(), conteos.recibidasHoy(),
				conteos.enProcesoHoy(), conteos.listasHoy(), conteos.secadosPorPesar(),
				conteos.costurasPorAutorizar(), problematicos.total(),
				problematicos.primerFolio(), conteos.pagadasHoy(), conteos.pendientesPagoHoy());
	}

	/** Si la orden tiene líneas de costura pendientes de autorización (§10). */
	public boolean costuraPendiente(Orden orden) {
		return ordenes.lineasPendientesDeAutorizacion(orden.id());
	}

	/**
	 * Hoy en la zona del negocio con el reloj inyectado (ADR-057): es la
	 * misma fecha que usa la regla de entrega hoy, de modo que la casilla
	 * renderizada y el servidor nunca discrepan.
	 */
	public LocalDate hoy() {
		return LocalDate.ofInstant(reloj.ahora(), configuracion.zona());
	}

	/**
	 * Fecha de entrega por defecto de una orden nueva (ADR-061), con la
	 * zona del negocio y el reloj inyectado:
	 * <ol>
	 *   <li>base: mañana; si mañana es domingo → lunes.</li>
	 *   <li>hoy miércoles con hora ≥ 15:00 → viernes (hoy+2).</li>
	 *   <li>si ya hay más de 7 órdenes vivas de lavado creadas hoy
	 *       (RECIBIDA/EN_PROCESO con línea `LAVADO`/`EXPRESS`) → hoy+2,
	 *       saltando el domingo al lunes. Ambas reglas de +2 no se suman.</li>
	 * </ol>
	 * Es solo el valor inicial del campo en la captura: editable a mano.
	 */
	public LocalDate fechaEntregaPorDefecto() {
		LocalDate hoy = hoy();
		java.time.LocalTime hora = reloj.ahora().atZone(configuracion.zona()).toLocalTime();
		LocalDate base;
		if (hoy.getDayOfWeek() == java.time.DayOfWeek.WEDNESDAY
				&& !hora.isBefore(java.time.LocalTime.of(15, 0))) {
			base = saltarDomingo(hoy.plusDays(2));
		}
		else {
			base = saltarDomingo(hoy.plusDays(1));
		}
		long desde = hoy.atStartOfDay(configuracion.zona()).toInstant().toEpochMilli();
		long hasta = hoy.plusDays(1).atStartOfDay(configuracion.zona()).toInstant()
			.toEpochMilli();
		if (ordenes.contarVivasDeLavado(desde, hasta) > 7) {
			base = saltarDomingo(hoy.plusDays(2));
		}
		return base;
	}

	/** El domingo de entrega se recorre al lunes siguiente. */
	private static LocalDate saltarDomingo(LocalDate fecha) {
		return fecha.getDayOfWeek() == java.time.DayOfWeek.SUNDAY ? fecha.plusDays(1) : fecha;
	}

	/**
	 * Vista previa de la captura (spec §7): resuelve el snapshot del catálogo
	 * y las reglas de las líneas con <strong>exactamente</strong> la misma
	 * resolución que hará {@link #crear}, y calcula con
	 * {@link CalculadoraOrden} sin escribir nada. Así lo agregado en pantalla
	 * siempre puede guardarse.
	 */
	public OrdenCalculada previsualizar(List<LineaSolicitada> lineas) {
		return previsualizar(lineas, null);
	}

	/**
	 * Vista previa con el cargo de domicilio cuando la nota lo trae adjunto
	 * (ADR-055): el total mostrado y el guardado deben ser idénticos. La
	 * validación de dirección y teléfono del cliente es del guardado, donde
	 * ya se conoce al cliente.
	 */
	public OrdenCalculada previsualizar(List<LineaSolicitada> lineas, Long domicilioMetros) {
		return previsualizar(lineas, domicilioMetros, null);
	}

	/**
	 * Vista previa con el modo de entrega elegido en el panel (ADR-056):
	 * {@code null} = recoger y entregar (factor 4).
	 */
	public OrdenCalculada previsualizar(List<LineaSolicitada> lineas, Long domicilioMetros,
			ModoDomicilio modo) {
		return previsualizar(lineas, domicilioMetros, modo, null);
	}

	/**
	 * Vista previa con pago (Fase 2): como la anterior, pero la promoción
	 * de miércoles se evalúa con el pago capturado —ahorro solo si el pago
	 * anticipado cubre el total ya con promo—. No valida el pago contra el
	 * total (eso es del guardado); el navegador nunca manda el total final.
	 */
	public OrdenCalculada previsualizar(List<LineaSolicitada> lineas, Long domicilioMetros,
			ModoDomicilio modo, PagoSolicitado pago) {
		return previsualizar(lineas, domicilioMetros, modo, pago, 0L, null, 0L);
	}

	/**
	 * Vista previa en contexto de edición (MEDIUM-1): recibe el anticipo
	 * previo y la promoción ya aplicada de la orden persistida, con el
	 * mismo criterio que el guardado —la promo se conserva aunque hoy no
	 * sea miércoles y el saldo visible descuenta lo ya pagado—.
	 */
	public OrdenCalculada previsualizar(List<LineaSolicitada> lineas, Long domicilioMetros,
			ModoDomicilio modo, PagoSolicitado pago, long anticipoPrevioCentavos,
			Long promocionPersistidaId, long ahorroPersistidoCentavos) {
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		List<LineaResuelta> resueltas = resolver(lineas);
		long domicilio = domicilioDe(domicilioMetros, modo).centavos();
		OrdenCalculada sinPromo = calcular(resueltas, domicilio);
		long montoPagado = montoParaPromo(pago, anticipoPrevioCentavos,
				sinPromo.total().centavos());
		return conPromocion(resueltas, sinPromo, domicilio, pago, montoPagado,
				promocionPersistidaId, ahorroPersistidoCentavos).calculada();
	}

	/** Resultado de evaluar la promoción: cálculo final y ahorro por línea. */
	private record PromoCalculo(OrdenCalculada calculada, Long promocionId,
			List<Long> ahorrosPorLinea) {
	}

	/**
	 * Promoción de miércoles (Fase 2, ADR-060): por línea de servicio con
	 * {@code permitePromocion} y promoción vigente hoy, el ahorro es
	 * {@code (precioKg − precioPromoKg) × pesoFacturable / 1000} con
	 * {@code roundHalfUp}. Aplica solo si el pago anticipado (efectivo o
	 * transferencia) cubre el total ya con promo; sin ese pago no hay
	 * promo, y un pago posterior no la aplica retroactivamente.
	 *
	 * <p>Edición (HIGH-1): si la orden ya trae {@code promocionPersistidaId},
	 * la fila se resuelve por id **sin exigir vigencia de hoy** y el ahorro
	 * se recalcula por línea con los precios/pesos actuales de las líneas
	 * calificables; la promo solo se limpia si no queda ninguna calificable.
	 * Si la fila ya no existe o está inactiva, se conserva el
	 * {@code ahorroPersistido} tal cual (sin recalcular a la baja).</p>
	 */
	private PromoCalculo conPromocion(List<LineaResuelta> resueltas,
			OrdenCalculada sinPromo, long domicilioCentavos, PagoSolicitado pago,
			long montoPagadoTotal, Long promocionPersistidaId, long ahorroPersistido) {
		List<Long> ahorros = new ArrayList<>(Collections.nCopies(resueltas.size(), 0L));
		LocalDate hoy = hoy();
		var promoPersistida = promocionPersistidaId == null ? null
				: catalogo.promocionPorId(promocionPersistidaId).orElse(null);
		boolean persistidaSinCatalogo = promocionPersistidaId != null
				&& (promoPersistida == null || !promoPersistida.activo());
		Long promocionId = null;
		boolean requierePago = false;
		long ahorroTotal = 0;
		for (int i = 0; i < resueltas.size(); i++) {
			LineaResuelta resuelta = resueltas.get(i);
			com.lavacontrol.catalogo.Promocion promo;
			if (promocionPersistidaId != null) {
				// Con promo persistida manda su fila por id (sin vigencia de
				// hoy); si falta o está inactiva no se recalcula nada.
				promo = promoPersistida != null && promoPersistida.activo()
						&& promoPersistida.servicioId() == resuelta.servicio().id()
						? promoPersistida : null;
			}
			else {
				promo = catalogo.promocionVigente(resuelta.servicio(), hoy).orElse(null);
			}
			if (promo == null) {
				continue;
			}
			long diferenciaKg = resuelta.calculable().variante().precioCentavos()
					- promo.precioPromocionalKgCentavos();
			if (diferenciaKg <= 0) {
				continue;
			}
			long gramos = sinPromo.lineas().get(i).pesoFacturable().gramos();
			long ahorroLinea = Dinero.redondearMitadArriba(
					Math.multiplyExact(diferenciaKg, gramos), 1000L);
			if (ahorroLinea <= 0) {
				continue;
			}
			ahorros.set(i, ahorroLinea);
			ahorroTotal = Math.addExact(ahorroTotal, ahorroLinea);
			promocionId = promo.id();
			requierePago = promo.requierePagoAnticipado();
		}
		if (persistidaSinCatalogo) {
			return promoPersistidaIntacta(resueltas, sinPromo, domicilioCentavos,
					promocionPersistidaId, ahorroPersistido);
		}
		if (promocionId == null || ahorroTotal <= 0) {
			return new PromoCalculo(sinPromo, null,
					Collections.nCopies(resueltas.size(), 0L));
		}
		boolean metodoOk = pago != null && pago.metodo() != null
				&& pago.metodo().admitePromocion();
		long totalConPromo = sinPromo.total().centavos() - ahorroTotal;
		boolean aplica = promocionPersistidaId != null || !requierePago
				|| (metodoOk && montoPagadoTotal >= totalConPromo);
		if (!aplica) {
			return new PromoCalculo(sinPromo, null,
					Collections.nCopies(resueltas.size(), 0L));
		}
		OrdenCalculada conPromo = calcular(resueltas, domicilioCentavos, ahorroTotal);
		return new PromoCalculo(conPromo, promocionId, ahorros);
	}

	/**
	 * La fila de la promo persistida ya no existe o está inactiva: se
	 * conserva el ahorro persistido tal cual (sin recalcular a la baja)
	 * mientras quede alguna línea calificable; sin ninguna, se limpia.
	 */
	private PromoCalculo promoPersistidaIntacta(List<LineaResuelta> resueltas,
			OrdenCalculada sinPromo, long domicilioCentavos, Long promocionId,
			long ahorroPersistido) {
		int primeraCalificable = -1;
		for (int i = 0; i < resueltas.size(); i++) {
			if (resueltas.get(i).servicio().permitePromocion()) {
				primeraCalificable = i;
				break;
			}
		}
		if (primeraCalificable < 0 || ahorroPersistido <= 0) {
			return new PromoCalculo(sinPromo, null,
					Collections.nCopies(resueltas.size(), 0L));
		}
		List<Long> ahorros = new ArrayList<>(Collections.nCopies(resueltas.size(), 0L));
		ahorros.set(primeraCalificable, ahorroPersistido);
		OrdenCalculada conPromo = calcular(resueltas, domicilioCentavos, ahorroPersistido);
		return new PromoCalculo(conPromo, promocionId, ahorros);
	}

	/** Pago ya aplicado por el servidor: monto, método, recibido y cambio. */
	private record PagoAplicado(MetodoPago metodo, Dinero aplicado, Dinero recibido,
			Dinero cambio) {
	}

	/**
	 * Aplica la intención de pago de captura/edición contra el total
	 * (rediseño ADR-061): en efectivo el aplicado es
	 * {@code min(recibido, total − anticipoPrevio)} —parcial como anticipo
	 * si no alcanza, total con cambio si sobra—; en tarjeta/transferencia
	 * el aplicado es el resto del total (pago total, sin cambio). Sin
	 * intención (o efectivo sin recibido) devuelve {@code null}.
	 */
	private static PagoAplicado aplicarPagoCaptura(PagoSolicitado pago, Dinero total,
			Dinero anticipoPrevio) {
		if (pago == null) {
			return null;
		}
		if (pago.recibido() != null && pago.recibido().centavos() < 0) {
			throw new ReglaNegocioException("El monto recibido no puede ser negativo.");
		}
		if (pago.metodo() == null) {
			throw new ReglaNegocioException("Elija el método de pago.");
		}
		long restante = Math.max(0, total.centavos() - anticipoPrevio.centavos());
		if (pago.metodo() == MetodoPago.EFECTIVO) {
			if (pago.recibido() == null || pago.recibido().centavos() <= 0) {
				return null;
			}
			long aplicado = Math.min(pago.recibido().centavos(), restante);
			if (aplicado <= 0) {
				return null;
			}
			return new PagoAplicado(pago.metodo(), new Dinero(aplicado), pago.recibido(),
					pago.recibido().menos(new Dinero(aplicado)));
		}
		if (restante <= 0) {
			return null;
		}
		return new PagoAplicado(pago.metodo(), new Dinero(restante), null, null);
	}

	/**
	 * Aplica un pago posterior sobre el saldo (rediseño ADR-061): en
	 * efectivo el aplicado es {@code min(recibido, saldo)} con su cambio;
	 * en tarjeta/transferencia el recibido lleva el monto a aplicar
	 * (obligatorio y ≤ saldo), sin cambio.
	 */
	private static PagoAplicado aplicarPagoPosterior(PagoSolicitado pago, Dinero saldo) {
		// L1: sin saldo no hay nada que aplicar; sin esta guarda el efectivo
		// aplicaría 0 y la inserción violaría el CHECK monto > 0 (500).
		if (saldo.centavos() <= 0) {
			throw new ReglaNegocioException("La orden ya está pagada.");
		}
		if (pago != null && pago.recibido() != null && pago.recibido().centavos() < 0) {
			throw new ReglaNegocioException("El monto recibido no puede ser negativo.");
		}
		if (pago == null || pago.metodo() == null) {
			throw new ReglaNegocioException("Elija el método de pago.");
		}
		if (pago.recibido() == null || pago.recibido().centavos() <= 0) {
			throw new ReglaNegocioException(pago.metodo() == MetodoPago.EFECTIVO
					? "Escriba el monto recibido en efectivo."
					: "Escriba el monto a aplicar.");
		}
		if (pago.metodo() == MetodoPago.EFECTIVO) {
			long aplicado = Math.min(pago.recibido().centavos(), saldo.centavos());
			return new PagoAplicado(pago.metodo(), new Dinero(aplicado), pago.recibido(),
					pago.recibido().menos(new Dinero(aplicado)));
		}
		if (pago.recibido().compararCon(saldo) > 0) {
			throw new ReglaNegocioException("El pago de "
					+ pesosTexto(pago.recibido().centavos())
					+ " no puede superar el saldo de la orden ("
					+ pesosTexto(saldo.centavos()) + ").");
		}
		return new PagoAplicado(pago.metodo(), pago.recibido(), null, null);
	}

	/** El pago listo para persistir junto a su orden (sin referencia). */
	private Pago aPago(long ordenId, PagoAplicado pago, Usuario actor, Instant ahora) {
		return new Pago(0, ordenId, pago.aplicado(), pago.metodo(), null, pago.recibido(),
				pago.cambio(), actor.id(), ahora);
	}

	/**
	 * Monto que cuenta para cubrir el total con promo: efectivo suma el
	 * anticipo previo y lo recibido; transferencia (pago total) cubre
	 * siempre; tarjeta nunca admite promo.
	 */
	private static long montoParaPromo(PagoSolicitado pago, long anticipoPrevioCentavos,
			long totalSinPromoCentavos) {
		if (pago == null || pago.metodo() == null) {
			return anticipoPrevioCentavos;
		}
		return switch (pago.metodo()) {
			case EFECTIVO -> anticipoPrevioCentavos
					+ (pago.recibido() == null ? 0 : pago.recibido().centavos());
			case TRANSFERENCIA -> Math.max(anticipoPrevioCentavos, totalSinPromoCentavos);
			case TARJETA -> anticipoPrevioCentavos;
		};
	}

	/** Monto en pesos para mensajes de regla, sin depender de la web. */
	private static String pesosTexto(long centavos) {
		long abs = Math.abs(centavos);
		return (centavos < 0 ? "-" : "") + "$" + (abs / 100) + "."
				+ String.format("%02d", abs % 100);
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
		return crear(clienteId, lineas, fechaEntregaEstimada, notas, null, actor);
	}

	/**
	 * Alta con entrega a domicilio opcional (ADR-055): {@code domicilioMetros}
	 * es la distancia de ida en metros —km con hasta 3 decimales— o
	 * {@code null} si el cliente recoge en el local. Con domicilio el cliente
	 * debe tener dirección y teléfono capturados, y el cargo se guarda con su
	 * snapshot en {@code domicilio_metros}/{@code domicilio_detalle}.
	 */
	public String crear(long clienteId, List<LineaSolicitada> lineas,
			LocalDate fechaEntregaEstimada, String notas, Long domicilioMetros,
			Usuario actor) {
		return crear(clienteId, lineas, fechaEntregaEstimada, notas, domicilioMetros,
				ModoDomicilio.COMPLETO, actor);
	}

	/**
	 * Alta con el modo de entrega elegido en el panel (ADR-056): el modo
	 * define el factor (4 recoger y entregar,2 solo entrega) y viaja en el
	 * snapshot; el cliente sigue necesitando dirección y teléfono.
	 */
	public String crear(long clienteId, List<LineaSolicitada> lineas,
			LocalDate fechaEntregaEstimada, String notas, Long domicilioMetros,
			ModoDomicilio modo, Usuario actor) {
		return crear(clienteId, lineas, fechaEntregaEstimada, notas, domicilioMetros, modo,
				null, actor);
	}

	/**
	 * Alta con pago capturado (Fase 2, ADR-060): el pago se valida contra
	 * el total —ya con la promoción de miércoles si aplica— antes de
	 * consumir el folio; {@code anticipo} y {@code saldo} quedan guardados
	 * en la misma transacción.
	 */
	public String crear(long clienteId, List<LineaSolicitada> lineas,
			LocalDate fechaEntregaEstimada, String notas, Long domicilioMetros,
			ModoDomicilio modo, PagoSolicitado pago, Usuario actor) {
		String folio = transaccion.execute(
				s -> altaDeOrden(clienteId, lineas, fechaEntregaEstimada, notas, domicilioMetros,
						modo, pago, actor));
		// La orden ya quedó confirmada: la cola se drena después del commit.
		procesarTickets();
		return folio;
	}

	/** El cuerpo transaccional del alta: aquí todo se revierte junto (§8). */
	private String altaDeOrden(long clienteId, List<LineaSolicitada> lineas,
			LocalDate fechaEntregaEstimada, String notas, Long domicilioMetros,
			ModoDomicilio modo, PagoSolicitado pago, Usuario actor) {
		exigirOperadorOAdministrador(actor, "capturar órdenes");
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		Cliente cliente = clientes.porId(clienteId);
		if (!cliente.activo()) {
			throw new ReglaNegocioException(
					"El cliente está desactivado y no puede recibir órdenes nuevas.");
		}
		// El cargo de domicilio se valida y se calcula antes de consumir el
		// folio (ADR-055): sin dirección o teléfono del cliente no hay envío.
		DomicilioCalculado domicilio = domicilioDe(domicilioMetros, modo, cliente);

		// Resolución del snapshot del catálogo (cargado una sola vez e
		// indexado por id) + validación de la línea como dato a persistir;
		// todo antes de tocar la secuencia del folio. Es la misma resolución
		// que usa la vista previa de la captura y la edición.
		List<LineaResuelta> resueltas = resolver(lineas);
		// El servidor calcula: aquí es donde viven las reglas de §7.1.
		OrdenCalculada calculadaSinPromo = calcular(resueltas, domicilio.centavos());
		PromoCalculo promo = conPromocion(resueltas, calculadaSinPromo, domicilio.centavos(),
				pago, montoParaPromo(pago, 0L, calculadaSinPromo.total().centavos()), null, 0L);
		OrdenCalculada calculada = promo.calculada();
		// Fase 2 (rediseño): el aplicado lo fija el servidor contra el total
		// ya con promo (efectivo: min(recibido, total); tarjeta/transf.: el
		// total), así nunca excede el total ni requiere rechazo por exceso.
		PagoAplicado pagoAplicado = aplicarPagoCaptura(pago, calculada.total(), Dinero.CERO);
		// ADR-057: la entrega hoy exige express; se decide ANTES de consumir
		// el folio, así un rechazo no gasta número de orden.
		validarEntregaHoy(fechaEntregaEstimada, resueltas);

		Instant ahora = reloj.ahora();
		int anio = LocalDate.ofInstant(ahora, ZonaNegocio.ZONA).getYear();
		int numero = ordenes.siguienteNumeroDeFolio(anio);
		String folio = PREFIJO_FOLIO + "-" + anio + "-" + String.format("%06d", numero);

		Dinero anticipo = pagoAplicado == null ? Dinero.CERO : pagoAplicado.aplicado();
		Orden orden = new Orden(0, folio, clienteId, EstadoOrden.RECIBIDA, ahora, ahora,
				fechaEntregaEstimada, calculada.subtotal(), promo.promocionId(),
				calculada.ahorro(),
				new Dinero(domicilio.centavos()), domicilio.metros(), domicilio.detalle(),
				calculada.iva(), calculada.total(), anticipo,
				calculada.total().menos(anticipo),
				actor.id(), 0, textoONulo(notas), null, Dinero.CERO, 0, false, List.of());
		long ordenId = ordenes.insertar(orden);

		for (OrdenItem item : aItems(ordenId, resueltas, calculada, actor, Map.of(),
				promo.ahorrosPorLinea())) {
			ordenes.insertarItem(item);
		}
		if (pagoAplicado != null) {
			pagos.insertar(aPago(ordenId, pagoAplicado, actor, ahora));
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
				ordenes.secadoPendiente(orden.id()),
				orden.saldo().centavos());
		orden.estado().exigirTransicion(destino, actor.rol(), recortar(motivo), guardas);

		// ADR-062: el atajo sincroniza los ítems en bloque (con su auditoría
		// por servicio) dentro de la misma transacción.
		sincronizarItemsSegunDestino(orden, destino, actor);
		long ahoraMillis = reloj.ahora().toEpochMilli();
		int filas = destino == EstadoOrden.LISTA
				? ordenes.fijarCompletada(orden.id(), ahoraMillis, orden.version())
				: ordenes.actualizarEstado(orden.id(), destino, ahoraMillis, orden.version());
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

	// --------------------------------------------------- estados por servicio (ADR-062)

	/** Un evento del historial cronológico del detalle. */
	public record EventoHistorial(Instant ocurridoAt, String actorNombre, String titulo,
			String resumen) {
	}

	/**
	 * Avanza un servicio un paso en la secuencia
	 * RECIBIDO→EN_PROCESO→COMPLETADO→ENTREGADO (escaneo del folio), con
	 * auditoría {@code SERVICIO_ESTADO} y sincronización de la orden:
	 * primer avance a EN_PROCESO mueve la orden, todos completados la
	 * pasan a LISTA (fijando {@code completado_at}) y todos entregados la
	 * pasan a ENTREGADA. Avanzar a ENTREGADO exige saldo 0 —persistiendo
	 * antes el cargo de almacenamiento si aplica—, igual que la entrega de
	 * la orden. Los ítems de una orden CANCELADA no avanzan.
	 */
	public void avanzarItem(String folio, int linea, Usuario actor) {
		exigirOperadorOAdministrador(actor, "avanzar estados por servicio");
		Orden orden = ordenPorFolio(folio);
		if (orden.estado() == EstadoOrden.CANCELADA) {
			throw new ReglaNegocioException(
					"La orden está cancelada: sus servicios no avanzan.");
		}
		OrdenItem item = itemDeLinea(orden, linea);
		EstadoServicio siguiente = item.estado().siguiente()
			.orElseThrow(() -> new ReglaNegocioException(
					"La línea " + linea + " ya está entregada."));
		if (siguiente == EstadoServicio.ENTREGADO) {
			persistirCargoAlmacenamiento(folio, actor);
			orden = ordenPorFolio(folio);
			item = itemDeLinea(orden, linea);
			if (orden.saldo().centavos() > 0) {
				throw new ReglaNegocioException("Esta nota tiene un saldo pendiente de "
						+ pesosTexto(orden.saldo().centavos())
						+ ". Regístrelo antes de entregar.");
			}
		}
		Orden ordenActual = orden;
		OrdenItem itemFinal = item;
		EstadoServicio destinoItem = siguiente;
		transaccion.execute(s -> {
			ordenes.actualizarEstadoItem(itemFinal.id(), destinoItem);
			auditarServicioEstado(ordenActual, itemFinal, destinoItem, actor);
			List<EstadoServicio> estados = ordenActual.items().stream()
				.map(i -> i.linea() == linea ? destinoItem : i.estado()).toList();
			sincronizarOrdenDesdeItems(ordenActual, estados, actor);
			return null;
		});
	}

	/**
	 * Avanza cada servicio un paso en una acción («Avanzar todos»): si
	 * algún paso llevara a ENTREGADO con saldo pendiente, persiste primero
	 * el cargo de almacenamiento y rechaza sin avanzar ninguno.
	 */
	public void avanzarTodos(String folio, Usuario actor) {
		exigirOperadorOAdministrador(actor, "avanzar estados por servicio");
		Orden orden = ordenPorFolio(folio);
		if (orden.estado() == EstadoOrden.CANCELADA) {
			throw new ReglaNegocioException(
					"La orden está cancelada: sus servicios no avanzan.");
		}
		boolean algunoAEntregado = orden.items().stream()
			.anyMatch(i -> i.estado() == EstadoServicio.COMPLETADO);
		if (algunoAEntregado) {
			persistirCargoAlmacenamiento(folio, actor);
			orden = ordenPorFolio(folio);
			if (orden.saldo().centavos() > 0) {
				throw new ReglaNegocioException("Esta nota tiene un saldo pendiente de "
						+ pesosTexto(orden.saldo().centavos())
						+ ". Regístrelo antes de entregar.");
			}
		}
		Orden ordenActual = orden;
		transaccion.execute(s -> {
			List<EstadoServicio> estados = new ArrayList<>();
			for (OrdenItem item : ordenActual.items()) {
				var siguiente = item.estado().siguiente();
				if (siguiente.isEmpty()) {
					estados.add(item.estado());
					continue;
				}
				ordenes.actualizarEstadoItem(item.id(), siguiente.get());
				auditarServicioEstado(ordenActual, item, siguiente.get(), actor);
				estados.add(siguiente.get());
			}
			sincronizarOrdenDesdeItems(ordenActual, estados, actor);
			return null;
		});
	}

	/** La línea por su número, o 404 si no existe en la orden. */
	private static OrdenItem itemDeLinea(Orden orden, int linea) {
		return orden.items().stream()
			.filter(candidata -> candidata.linea() == linea)
			.findFirst()
			.orElseThrow(() -> new NoEncontradoException("Línea no encontrada."));
	}

	/** Audita un avance granular con línea, descripción y ambos estados. */
	private void auditarServicioEstado(Orden orden, OrdenItem item, EstadoServicio destino,
			Usuario actor) {
		Map<String, Object> antes = new LinkedHashMap<>();
		antes.put("linea", item.linea());
		antes.put("descripcion", item.descripcion());
		antes.put("estado_antes", item.estado().etiqueta());
		Map<String, Object> despues = new LinkedHashMap<>(antes);
		despues.put("estado_antes", item.estado().etiqueta());
		despues.put("estado_despues", destino.etiqueta());
		auditoria.registrar(ENTIDAD, orden.folio(), "SERVICIO_ESTADO", actor.id(), antes,
				despues);
	}

	/** Sincroniza el estado de la orden desde los estados de sus ítems. */
	private void sincronizarOrdenDesdeItems(Orden orden, List<EstadoServicio> estados,
			Usuario actor) {
		boolean todosEntregados = estados.stream().allMatch(e -> e == EstadoServicio.ENTREGADO);
		boolean todosCompletados = !estados.isEmpty() && estados.stream()
			.allMatch(e -> e == EstadoServicio.COMPLETADO || e == EstadoServicio.ENTREGADO)
			&& estados.stream().anyMatch(e -> e == EstadoServicio.COMPLETADO);
		EstadoOrden destino = null;
		if (todosEntregados) {
			destino = EstadoOrden.ENTREGADA;
		}
		else if (todosCompletados && orden.estado() != EstadoOrden.LISTA) {
			destino = EstadoOrden.LISTA;
		}
		else if (orden.estado() == EstadoOrden.RECIBIDA
				&& estados.stream().anyMatch(e -> e != EstadoServicio.RECIBIDO)) {
			destino = EstadoOrden.EN_PROCESO;
		}
		if (destino == null || orden.estado() == destino) {
			return;
		}
		long ahora = reloj.ahora().toEpochMilli();
		int filas = destino == EstadoOrden.LISTA
				? ordenes.fijarCompletada(orden.id(), ahora, orden.version())
				: ordenes.actualizarEstado(orden.id(), destino, ahora, orden.version());
		if (filas != 1) {
			throw new ConflictoException(
					"La orden cambió mientras se actualizaba: vuelva a intentarlo.");
		}
		Map<String, Object> antes = new LinkedHashMap<>();
		antes.put("estado", orden.estado().name());
		Map<String, Object> despues = new LinkedHashMap<>();
		despues.put("estado", destino.name());
		auditoria.registrar(ENTIDAD, orden.folio(), "ORDEN_ESTADO", actor.id(), antes, despues);
	}

	/**
	 * Sincroniza los ítems en bloque para los atajos de un clic del detalle
	 * (ADR-062): procesar pasa RECIBIDO→EN_PROCESO; marcar lista exige y
	 * sincroniza COMPLETADO (pasando por EN_PROCESO si hace falta); entregar
	 * marca ENTREGADO; el reproceso vuelve COMPLETADO→EN_PROCESO. Cada paso
	 * audita {@code SERVICIO_ESTADO}. Cancelar no toca los ítems.
	 */
	private void sincronizarItemsSegunDestino(Orden orden, EstadoOrden destino,
			Usuario actor) {
		EstadoServicio objetivo = switch (destino) {
			case EN_PROCESO -> EstadoServicio.EN_PROCESO;
			case LISTA -> EstadoServicio.COMPLETADO;
			case ENTREGADA -> EstadoServicio.ENTREGADO;
			default -> null;
		};
		if (objetivo == null) {
			return;
		}
		for (OrdenItem item : orden.items()) {
			EstadoServicio actual = item.estado();
			while (actual != objetivo) {
				EstadoServicio siguiente;
				if (objetivo == EstadoServicio.EN_PROCESO
						&& actual == EstadoServicio.COMPLETADO) {
					siguiente = EstadoServicio.EN_PROCESO;
				}
				else if (actual.siguiente().isPresent()
						&& actual.siguiente().get().ordinal() <= objetivo.ordinal()) {
					siguiente = actual.siguiente().get();
				}
				else {
					break;
				}
				ordenes.actualizarEstadoItem(item.id(), siguiente);
				auditarServicioEstado(orden, item, siguiente, actor);
				actual = siguiente;
			}
		}
	}

	// ------------------------------------------------------- almacenamiento (ADR-062)

	/** Cargo de almacenamiento calculado hoy para la orden (sin persistir). */
	public CalculadoraAlmacenamiento.Cargo cargoAlmacenamiento(Orden orden) {
		return CalculadoraAlmacenamiento.calcular(orden.completadoAt(), hoy(),
				configuracion.zona(), orden.almacenamientoCancelado(), orden.estado());
	}

	/**
	 * Persiste el cargo de almacenamiento vigente (si hay días cobrables
	 * nuevos) sumándolo al saldo, con auditoría
	 * {@code ALMACENAMIENTO_CARGADO}. Si ya estaba persistido el mismo
	 * monto no duplica; solo suma los días nuevos desde el último intento.
	 * Devuelve el cargo total calculado.
	 */
	public CalculadoraAlmacenamiento.Cargo persistirCargoAlmacenamiento(String folio,
			Usuario actor) {
		exigirOperadorOAdministrador(actor, "cobrar el almacenamiento");
		Orden orden = ordenPorFolio(folio);
		CalculadoraAlmacenamiento.Cargo cargo = cargoAlmacenamiento(orden);
		if (orden.almacenamientoCancelado() || cargo.dias() <= 0) {
			return cargo;
		}
		int diasPersistidos = orden.almacenamientoDias();
		if (cargo.dias() <= diasPersistidos) {
			return new CalculadoraAlmacenamiento.Cargo(diasPersistidos,
					orden.almacenamiento().centavos());
		}
		long centavosNuevos = cargo.centavos() - orden.almacenamiento().centavos();
		Dinero nuevoSaldo = orden.saldo().mas(new Dinero(centavosNuevos));
		transaccion.execute(s -> {
			int filas = ordenes.actualizarAlmacenamiento(orden.id(),
					new Dinero(cargo.centavos()), cargo.dias(), false, nuevoSaldo,
					reloj.ahora().toEpochMilli(), orden.version());
			if (filas != 1) {
				throw new ConflictoException(
						"La orden cambió mientras se cobraba el almacenamiento: "
								+ "vuelva a intentarlo.");
			}
			Map<String, Object> antes = new LinkedHashMap<>();
			antes.put("dias", diasPersistidos);
			antes.put("monto_centavos", orden.almacenamiento().centavos());
			antes.put("saldo_centavos", orden.saldo().centavos());
			Map<String, Object> despues = new LinkedHashMap<>(antes);
			despues.put("dias", cargo.dias());
			despues.put("monto_centavos", cargo.centavos());
			despues.put("saldo_centavos", nuevoSaldo.centavos());
			auditoria.registrar(ENTIDAD, orden.folio(), "ALMACENAMIENTO_CARGADO", actor.id(),
					antes, despues);
			return null;
		});
		return cargo;
	}

	/**
	 * Cancela el cargo de almacenamiento (solo Administrador, sin motivo):
	 * marca {@code almacenamiento_cancelado}, deja el cargo en 0 y recalcula
	 * el saldo quitando lo persistido, con auditoría
	 * {@code ALMACENAMIENTO_CANCELADO}.
	 */
	public void cancelarAlmacenamiento(String folio, Usuario actor) {
		exigirAdministrador(actor, "cancelar el almacenamiento");
		Orden orden = ordenPorFolio(folio);
		if (orden.almacenamientoCancelado()) {
			throw new ReglaNegocioException(
					"El almacenamiento de esta orden ya está cancelado.");
		}
		CalculadoraAlmacenamiento.Cargo cargo = cargoAlmacenamiento(orden);
		long montoPersistido = orden.almacenamiento().centavos();
		long montoRef = montoPersistido > 0 ? montoPersistido : cargo.centavos();
		int diasRef = montoPersistido > 0 ? orden.almacenamientoDias() : cargo.dias();
		if (montoRef <= 0) {
			throw new ReglaNegocioException(
					"No hay cargo de almacenamiento para cancelar.");
		}
		transaccion.execute(s -> {
			Dinero nuevoSaldo = orden.saldo().menos(new Dinero(montoPersistido));
			int filas = ordenes.actualizarAlmacenamiento(orden.id(), Dinero.CERO, 0, true,
					nuevoSaldo, reloj.ahora().toEpochMilli(), orden.version());
			if (filas != 1) {
				throw new ConflictoException(
						"La orden cambió mientras se cancelaba el almacenamiento: "
								+ "vuelva a intentarlo.");
			}
			Map<String, Object> antes = new LinkedHashMap<>();
			antes.put("dias", diasRef);
			antes.put("monto_centavos", montoRef);
			antes.put("saldo_centavos", orden.saldo().centavos());
			Map<String, Object> despues = new LinkedHashMap<>();
			despues.put("dias", 0);
			despues.put("monto_centavos", 0L);
			despues.put("saldo_centavos", nuevoSaldo.centavos());
			auditoria.registrar(ENTIDAD, orden.folio(), "ALMACENAMIENTO_CANCELADO",
					actor.id(), antes, despues);
			return null;
		});
	}

	// ------------------------------------------------------------ historial (ADR-062)

	/**
	 * Reconstrucción cronológica de la orden desde {@code evento_auditoria}
	 * (entidades ORDEN y TICKET del folio), en orden inverso, con actor y
	 * resumen antes→después en lenguaje llano —sin hashes ni tecnicismos—.
	 */
	public List<EventoHistorial> historial(String folio, Usuario actor) {
		exigirOperadorOAdministrador(actor, "consultar el historial");
		Orden orden = ordenPorFolio(folio);
		// Consulta por entidad+folio en SQL (sin truncado global por eventos
		// ajenos, M2); el despliegue muestra los 100 más recientes de la orden.
		List<com.lavacontrol.audit.AuditoriaFila> filas = new ArrayList<>();
		for (String entidad : List.of(ENTIDAD, "TICKET")) {
			filas.addAll(auditoria.porEntidadYId(entidad, orden.folio(), 100));
		}
		filas.sort((a, b) -> Long.compare(b.evento().id(), a.evento().id()));
		if (filas.size() > 100) {
			filas = new ArrayList<>(filas.subList(0, 100));
		}
		return filas.stream().map(this::historialDe).toList();
	}

	/** Traduce un evento de auditoría a título y resumen legibles. */
	private EventoHistorial historialDe(com.lavacontrol.audit.AuditoriaFila fila) {
		var evento = fila.evento();
		String actorNombre = fila.actorNombre() == null ? "Sistema" : fila.actorNombre();
		String antes = evento.antes();
		String despues = evento.despues();
		String titulo;
		String resumen;
		switch (evento.accion()) {
			case "ORDEN_CREADA" -> {
				titulo = "Orden creada";
				resumen = "Total " + pesosTexto(numero(despues, "total_centavos", 0L))
						+ " · Saldo " + pesosTexto(numero(despues, "saldo_centavos", 0L));
			}
			case "ORDEN_EDITADA" -> {
				titulo = "Orden editada";
				long lineas = despues == null ? 0
						: despues.split("\"linea\"", -1).length - 1;
				resumen = "Total " + pesosTexto(numero(antes, "total_centavos", 0L)) + " → "
						+ pesosTexto(numero(despues, "total_centavos", 0L)) + " · Saldo "
						+ pesosTexto(numero(antes, "saldo_centavos", 0L)) + " → "
						+ pesosTexto(numero(despues, "saldo_centavos", 0L)) + " · " + lineas
						+ " líneas";
			}
			case "ORDEN_ESTADO" -> {
				titulo = "Cambio de estado";
				resumen = etiquetaEstado(texto(antes, "estado")) + " → "
						+ etiquetaEstado(texto(despues, "estado"));
			}
			case "SERVICIO_ESTADO" -> {
				titulo = "Estado de servicio";
				resumen = "Línea " + numero(despues, "linea", 0L) + " "
						+ texto(despues, "descripcion") + ": "
						+ texto(despues, "estado_antes") + " → "
						+ texto(despues, "estado_despues");
			}
			case "COSTURA_AUTORIZADA", "COSTURA_RECHAZADA" -> {
				titulo = evento.accion().equals("COSTURA_AUTORIZADA")
						? "Costura autorizada" : "Costura rechazada";
				resumen = "Línea " + numero(despues, "linea", 0L) + " "
						+ texto(despues, "descripcion");
			}
			case "PAGO_REGISTRADO" -> {
				titulo = "Pago registrado";
				resumen = "Pago " + pesosTexto(numero(despues, "pago_centavos", 0L)) + " · Saldo "
						+ pesosTexto(numero(antes, "saldo_centavos", 0L)) + " → "
						+ pesosTexto(numero(despues, "saldo_centavos", 0L));
			}
			case "ALMACENAMIENTO_CARGADO" -> {
				titulo = "Cargo de almacenamiento";
				resumen = numero(despues, "dias", 0L) + " días = "
						+ pesosTexto(numero(despues, "monto_centavos", 0L)) + " · Saldo "
						+ pesosTexto(numero(despues, "saldo_centavos", 0L));
			}
			case "ALMACENAMIENTO_CANCELADO" -> {
				titulo = "Almacenamiento cancelado";
				resumen = "Se canceló el cargo de "
						+ pesosTexto(numero(antes, "monto_centavos", 0L)) + " · Saldo "
						+ pesosTexto(numero(despues, "saldo_centavos", 0L));
			}
			case "TICKET_IMPRESO", "TICKET_FALLIDO", "TICKET_REIMPRESO" -> {
				titulo = "Ticket";
				String copia = texto(despues, "copia");
				try {
					copia = com.lavacontrol.ticket.TicketCopy.valueOf(copia).etiqueta();
				}
				catch (IllegalArgumentException ex) {
					copia = "copia";
				}
				resumen = "Ticket " + copia + " " + switch (evento.accion()) {
					case "TICKET_IMPRESO" -> "impreso";
					case "TICKET_FALLIDO" -> "fallido";
					default -> "reimpreso";
				};
			}
			default -> {
				titulo = evento.accion().replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
				resumen = "";
			}
		}
		return new EventoHistorial(evento.ocurridoAt(), actorNombre, titulo, resumen);
	}

	/** Etiqueta llana de un estado de orden guardado como enum. */
	private static String etiquetaEstado(String nombre) {
		try {
			return EstadoOrden.valueOf(nombre).etiqueta();
		}
		catch (IllegalArgumentException ex) {
			return nombre == null ? "" : nombre;
		}
	}

	/** Extrae un campo texto del JSON guardado (sin exponer tecnicismos). */
	private static String texto(String json, String clave) {
		if (json == null) {
			return "";
		}
		var m = java.util.regex.Pattern
			.compile("\"" + clave + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
		return m.find() ? m.group(1) : "";
	}

	/** Extrae un campo numérico del JSON guardado; ausente = respaldo. */
	private static long numero(String json, String clave, long respaldo) {
		if (json == null) {
			return respaldo;
		}
		var m = java.util.regex.Pattern
			.compile("\"" + clave + "\"\\s*:\\s*(-?\\d+)").matcher(json);
		return m.find() ? Long.parseLong(m.group(1)) : respaldo;
	}

	/**
	 * Edita las líneas de una orden (spec §14 y ADR-056): solo operador o
	 * administrador y solo mientras esté en {@code RECIBIDA} o
	 * {@code EN_PROCESO}; en cualquier otro estado se rechaza como regla
	 * (422). Usa la misma resolución y el mismo cálculo que el alta —
	 * incluida la regla de venta y el cliente activo—, reemplaza los ítems
	 * completos en la misma transacción y actualiza totales con bloqueo
	 * optimista. Folio, cliente y estado no cambian. Cambiar el monto de una
	 * línea de precio variable es solo del administrador (403 para el
	 * operador).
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
		return editar(folio, lineas, null, null, actor);
	}

	/**
	 * Edición con entrega a domicilio opcional (ADR-055): mismas reglas que
	 * {@link #crear}; el cargo se recalcula con los parámetros vigentes y se
	 * vuelve a guardar con su snapshot —las órdenes históricas no se tocan—.
	 */
	public Orden editar(String folio, List<LineaSolicitada> lineas, Long domicilioMetros,
			Usuario actor) {
		return editar(folio, lineas, domicilioMetros, null, actor);
	}

	/**
	 * Edición con el modo de entrega elegido en el panel (ADR-056). Opera en
	 * {@code RECIBIDA} y {@code EN_PROCESO}; el monto de una línea de precio
	 * variable solo lo cambia el administrador (ADR-056).
	 */
	public Orden editar(String folio, List<LineaSolicitada> lineas, Long domicilioMetros,
			ModoDomicilio modo, Usuario actor) {
		return editar(folio, lineas, domicilioMetros, modo, null, actor);
	}

	/**
	 * Edición con pago nuevo (Fase 2, ADR-060): los pagos existentes se
	 * conservan; el pago capturado ahora se suma al anticipo. Si el nuevo
	 * total baja de lo ya pagado (anterior + nuevo), se rechaza el guardado.
	 */
	public Orden editar(String folio, List<LineaSolicitada> lineas, Long domicilioMetros,
			ModoDomicilio modo, PagoSolicitado pago, Usuario actor) {
		Orden editada = transaccion.execute(
				s -> editarDeOrden(folio, lineas, domicilioMetros, modo, pago, actor));
		// La edición ya quedó confirmada: la cola se drena después del commit.
		procesarTickets();
		return editada;
	}

	/** El cuerpo transaccional de la edición: aquí todo se revierte junto. */
	private Orden editarDeOrden(String folio, List<LineaSolicitada> lineas, Long domicilioMetros,
			ModoDomicilio modo, PagoSolicitado pago, Usuario actor) {
		exigirOperadorOAdministrador(actor, "editar órdenes");
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		Orden orden = ordenes.porFolio(recortar(folio))
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));
		if (orden.estado() != EstadoOrden.RECIBIDA
				&& orden.estado() != EstadoOrden.EN_PROCESO) {
			throw new ReglaNegocioException(
					"Solo se editan órdenes en estado RECIBIDA o EN_PROCESO: la orden "
							+ orden.folio() + " está en " + orden.estado().name() + ".");
		}
		Cliente cliente = clientes.porId(orden.clienteId());
		if (!cliente.activo()) {
			throw new ReglaNegocioException(
					"El cliente está desactivado: la orden no se puede editar.");
		}
		// Cambiar el monto de una línea de precio variable es solo del admin
		// (ADR-056): se verifica antes de tocar nada.
		exigirCambioDeMontoAutorizado(orden, lineas, actor);
		DomicilioCalculado domicilio = domicilioDe(domicilioMetros, modo, cliente);

		List<LineaResuelta> resueltas = resolver(lineas);
		OrdenCalculada calculadaSinPromo = calcular(resueltas, domicilio.centavos());
		PromoCalculo promo = conPromocion(resueltas, calculadaSinPromo, domicilio.centavos(),
				pago, montoParaPromo(pago, orden.anticipo().centavos(),
						calculadaSinPromo.total().centavos()),
				orden.promocionId(), orden.ahorro().centavos());
		OrdenCalculada calculada = promo.calculada();
		PagoAplicado pagoAplicado = aplicarPagoCaptura(pago, calculada.total(),
				orden.anticipo());
		long anticipoTotal = orden.anticipo().centavos()
				+ (pagoAplicado == null ? 0 : pagoAplicado.aplicado().centavos());
		// Fase 2/ADR-062: los pagos existentes se conservan y el cargo de
		// almacenamiento ya persistido se suma al cobrable (M3: no se pierde
		// al editar tras un reproceso; cancelado no suma). La guarda contra
		// lo ya pagado se evalúa contra esa misma suma.
		long cargoPersistido = orden.almacenamientoCancelado() ? 0
				: orden.almacenamiento().centavos();
		long totalCobrable = calculada.total().centavos() + cargoPersistido;
		if (anticipoTotal > totalCobrable) {
			throw new ReglaNegocioException("El total de la orden ("
					+ pesosTexto(totalCobrable)
					+ ") es menor que lo ya pagado (" + pesosTexto(anticipoTotal)
					+ "): corrija las líneas o quite el pago nuevo.");
		}
		Dinero anticipo = new Dinero(anticipoTotal);
		Dinero saldo = new Dinero(totalCobrable).menos(anticipo);
		// ADR-057: la fecha de la orden no cambia al editar (§14), así que la
		// regla usa la persistida y se decide ANTES de tocar los ítems.
		validarEntregaHoy(orden.fechaEntregaEstimada(), resueltas);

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
		List<OrdenItem> nuevos = aItems(orden.id(), resueltas, calculada, actor, previos,
				promo.ahorrosPorLinea());
		for (OrdenItem item : nuevos) {
			ordenes.insertarItem(item);
		}
		if (pagoAplicado != null) {
			pagos.insertar(aPago(orden.id(), pagoAplicado, actor, reloj.ahora()));
		}

		// El cargo de domicilio se actualiza antes del total: si el chequeo
		// optimista falla, la transacción revierte todo junto (ADR-055).
		ordenes.actualizarDomicilio(orden.id(), new Dinero(domicilio.centavos()),
				domicilio.metros(), domicilio.detalle());

		int filas = ordenes.actualizarTotalesConPago(orden.id(), calculada.subtotal(),
				calculada.iva(), calculada.total(), anticipo, saldo, promo.promocionId(),
				calculada.ahorro(), reloj.ahora().toEpochMilli(), orden.version());
		if (filas != 1) {
			throw new ConflictoException(
					"La orden cambió mientras se actualizaba: vuelva a intentarlo.");
		}

		Map<String, Object> despues = mapaEdicion(calculada.subtotal(), calculada.iva(),
				calculada.total(), saldo, nuevos);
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
	 * reciente (spec §10, UX §5.6), de órdenes en {@code RECIBIDA} o
	 * {@code EN_PROCESO} y con tope de {@value #LIMITE_PENDIENTES}. Solo
	 * administrador: la cola también está protegida por el filtro de
	 * {@code SecurityConfig}.
	 */
	public List<LineaPendiente> pendientesDeAutorizacion(Usuario actor) {
		exigirAdministrador(actor, "ver la cola de autorizaciones");
		return ordenes.pendientesDeAutorizacion(LIMITE_PENDIENTES);
	}

	/**
	 * Autoriza una línea de costura (spec §10): solo administrador y solo en
	 * una orden {@code RECIBIDA} o {@code EN_PROCESO}. Se identifica por folio
	 * y número de línea —nunca se expone el id interno—; firma la línea con el
	 * actor y el monto no cambia, constancia que deja {@code COSTURA_AUTORIZADA}.
	 * Si al firmar queda sin pendientes, se encolan las tres copias en la misma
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
	 * Reimpresión completa (Tanda B): en una acción crea la reimpresión de
	 * cada copia elegible (último trabajo IMPRESO o FALLIDO), audita cada
	 * una y procesa la cola al final. Sin elegibles no crea nada y
	 * devuelve 0.
	 */
	public int reimprimirTickets(String folio, Usuario actor) {
		exigirOperadorOAdministrador(actor, "reimprimir tickets");
		Orden orden = ordenPorFolio(folio);
		int reimpresas = tickets.reimprimirElegibles(orden.id(), folio, actor.id());
		procesarTickets();
		return reimpresas;
	}

	/** Los pagos registrados de la orden, del más antiguo al más reciente. */
	public List<Pago> pagosDe(String folio, Usuario actor) {
		exigirOperadorOAdministrador(actor, "consultar pagos");
		return pagos.porOrden(ordenPorFolio(folio).id());
	}

	/**
	 * Registra un pago posterior sobre el saldo (Fase 2, ADR-060): mismas
	 * validaciones que al capturar (método obligatorio, recibido ≥ monto
	 * en efectivo, monto ≤ saldo). Inserta el pago inmutable, actualiza
	 * anticipo/saldo con bloqueo optimista y audita {@code PAGO_REGISTRADO}.
	 * No aplica la promoción retroactivamente.
	 */
	public void registrarPago(String folio, PagoSolicitado pago, Usuario actor) {
		exigirOperadorOAdministrador(actor, "registrar pagos");
		Orden orden = ordenPorFolio(folio);
		// LOW-1: en estados terminales no se registra ningún pago.
		if (orden.estado().esTerminal()) {
			throw new ReglaNegocioException("No se pueden registrar pagos en una orden "
					+ orden.estado().etiqueta().toLowerCase(java.util.Locale.ROOT) + ": "
					+ orden.folio() + " ya está en estado "
					+ orden.estado().etiqueta() + ".");
		}
		PagoAplicado aplicado = aplicarPagoPosterior(pago, orden.saldo());
		transaccion.execute(s -> {
			Instant ahora = reloj.ahora();
			pagos.insertar(aPago(orden.id(), aplicado, actor, ahora));
			Dinero anticipo = orden.anticipo().mas(aplicado.aplicado());
			Dinero saldo = orden.saldo().menos(aplicado.aplicado());
			int filas = ordenes.actualizarTotalesConPago(orden.id(), orden.subtotal(),
					orden.iva(), orden.total(), anticipo, saldo, orden.promocionId(),
					orden.ahorro(), ahora.toEpochMilli(), orden.version());
			if (filas != 1) {
				throw new ConflictoException(
						"La orden cambió mientras se registraba el pago: vuelva a intentarlo.");
			}
			Map<String, Object> antes = new LinkedHashMap<>();
			antes.put("anticipo_centavos", orden.anticipo().centavos());
			antes.put("saldo_centavos", orden.saldo().centavos());
			Map<String, Object> despues = new LinkedHashMap<>(antes);
			despues.put("anticipo_centavos", anticipo.centavos());
			despues.put("saldo_centavos", saldo.centavos());
			despues.put("pago_centavos", aplicado.aplicado().centavos());
			despues.put("metodo", aplicado.metodo().name());
			auditoria.registrar(ENTIDAD, orden.folio(), "PAGO_REGISTRADO", actor.id(),
					antes, despues);
			return null;
		});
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
	 * obligatorio y orden {@code RECIBIDA} o {@code EN_PROCESO}. La línea
	 * <strong>no</strong> se borra ni se firma: sigue pendiente hasta que la
	 * operadora la corrija editando la orden; el motivo vive en
	 * {@code COSTURA_RECHAZADA} (en esta fase no hay columna para él).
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

	/**
	 * La cola opera mientras la orden se puede editar: {@code RECIBIDA} y
	 * {@code EN_PROCESO} (§10 y ADR-056). Una orden cancelada o ya lista no
	 * exhibe ni firma costuras pendientes.
	 */
	private static void exigirColaOperable(Orden orden) {
		if (orden.estado() != EstadoOrden.RECIBIDA
				&& orden.estado() != EstadoOrden.EN_PROCESO) {
			throw new ReglaNegocioException(
					"La cola de autorizaciones solo opera sobre órdenes en RECIBIDA o "
							+ "EN_PROCESO: la orden " + orden.folio() + " está en "
							+ orden.estado().name() + ".");
		}
	}

	private static void exigirAdministrador(Usuario actor, String accion) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccesoDenegadoException("Solo el administrador puede " + accion + ".");
		}
	}

	/**
	 * Cambiar el <strong>monto</strong> de una línea de precio variable —
	 * costura o tintorería— es solo del administrador (ADR-056). La línea
	 * publicada se empareja con la persistida por su <strong>servicio,
	 * variante y monto</strong> (nunca por la descripción, que la operadora
	 * puede cambiar para evadir el control), prefiriendo la misma posición.
	 * Una línea en la misma posición con el mismo servicio y variante pero
	 * otro monto es un cambio de monto y exige administrador; también lo
	 * exige cualquier línea variable nueva en {@code EN_PROCESO}. En
	 * {@code RECIBIDA} el operador puede agregar una línea variable nueva
	 * —queda pendiente de autorización (ADR-051)— y puede borrar una línea
	 * previa aunque las demás se desplacen de posición: el monto que
	 * sobrevive es el de una línea que ya existía.
	 */
	private void exigirCambioDeMontoAutorizado(Orden orden, List<LineaSolicitada> lineas,
			Usuario actor) {
		Set<Long> idsVariables = new HashSet<>();
		for (Servicio servicio : catalogo.todos()) {
			if (servicio.tipo() == TipoCalculo.PRECIO_VARIABLE) {
				idsVariables.add(servicio.id());
			}
		}
		if (idsVariables.isEmpty()) {
			return;
		}
		Map<Integer, OrdenItem> previos = new LinkedHashMap<>();
		for (OrdenItem item : orden.items()) {
			previos.put(item.linea(), item);
		}
		Set<Integer> emparejados = new HashSet<>();
		for (int i = 0; i < lineas.size(); i++) {
			LineaSolicitada linea = lineas.get(i);
			if (!idsVariables.contains(linea.servicioId())) {
				continue;
			}
			OrdenItem previo = emparejarLineaVariable(previos, emparejados, i + 1, linea);
			if (previo != null) {
				emparejados.add(previo.linea());
				continue;
			}
			OrdenItem enPosicion = previos.get(i + 1);
			boolean mismaLineaEnPosicion = enPosicion != null
					&& enPosicion.servicioId() == linea.servicioId()
					&& Objects.equals(enPosicion.varianteId(), linea.varianteId());
			if (mismaLineaEnPosicion || orden.estado() == EstadoOrden.EN_PROCESO) {
				// Cambiar el monto de la línea de esa posición o agregar una
				// línea variable nueva en proceso: lo decide el administrador.
				exigirAdministrador(actor,
						"cambiar el monto de un servicio de precio variable");
			}
		}
	}

	/**
	 * Busca la línea persistida que corresponde a una línea variable publicada
	 * sin mirar la descripción: mismo servicio, misma variante y mismo monto.
	 * Se prefiere la de la misma posición; si no, una línea previa aún sin
	 * emparejar —la operadora pudo borrar una línea anterior y desplazar las
	 * siguientes—.
	 */
	private static OrdenItem emparejarLineaVariable(Map<Integer, OrdenItem> previos,
			Set<Integer> emparejados, int posicion, LineaSolicitada linea) {
		OrdenItem enPosicion = previos.get(posicion);
		if (mismaLineaVariable(enPosicion, emparejados, linea)) {
			return enPosicion;
		}
		for (OrdenItem previo : previos.values()) {
			if (mismaLineaVariable(previo, emparejados, linea)) {
				return previo;
			}
		}
		return null;
	}

	private static boolean mismaLineaVariable(OrdenItem previo, Set<Integer> emparejados,
			LineaSolicitada linea) {
		return previo != null
				&& !emparejados.contains(previo.linea())
				&& previo.servicioId() == linea.servicioId()
				&& Objects.equals(previo.varianteId(), linea.varianteId())
				&& previo.precioUnitario().centavos() == linea.montoCentavos();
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
	 * Entrega hoy solo con lavado express (ADR-057): si la fecha de entrega
	 * es <strong>hoy</strong> en la zona del negocio y ninguna línea final
	 * es del servicio {@code EXPRESS}, se rechaza como regla (422). La
	 * detección es por el código del catálogo resuelto, nunca por el texto
	 * de la pantalla. Una línea final de express siempre trae kilos &gt; 0
	 * —la calculadora rechaza el resto—, así que su sola presencia cumple
	 * la regla. Sin fecha no hay regla que aplicar.
	 *
	 * @param fechaEntrega fecha de entrega de la orden (puede ser {@code null})
	 * @param resueltas    líneas finales ya resueltas contra el catálogo
	 * @throws ReglaNegocioException si es hoy y la nota no tiene express
	 */
	private void validarEntregaHoy(LocalDate fechaEntrega, List<LineaResuelta> resueltas) {
		if (fechaEntrega == null || !fechaEntrega.equals(hoy())) {
			return;
		}
		boolean express = resueltas.stream()
			.anyMatch(resuelta -> CODIGO_EXPRESS.equals(resuelta.servicio().codigo()));
		if (!express) {
			throw new ReglaNegocioException(ENTREGA_HOY_SIN_EXPRESS);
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
							new Peso(solicitada.pesoGramos()), solicitada.montoCentavos(), 1,
							solicitada.pendiente())));
		}
		return resueltas;
	}

	/**
	 * El cálculo puro de las líneas ya resueltas, con el cargo de domicilio
	 * cuando la nota lo trae (spec §7.1, ADR-055): {@code total = subtotal −
	 * ahorro + domicilio} y el IVA sobre ese total.
	 */
	private static OrdenCalculada calcular(List<LineaResuelta> resueltas,
			long domicilioCentavos) {
		return calcular(resueltas, domicilioCentavos, 0L);
	}

	private static OrdenCalculada calcular(List<LineaResuelta> resueltas,
			long domicilioCentavos, long ahorroCentavos) {
		return CalculadoraOrden.calcular(
				resueltas.stream().map(LineaResuelta::calculable).toList(), ahorroCentavos,
				domicilioCentavos);
	}

	// ------------------------------------------------------- domicilio (§5.1.3)

	/** El cargo de domicilio de una orden, con su snapshot para guardar. */
	private record DomicilioCalculado(long centavos, Long metros, String detalle) {
	}

	/** Sin entrega: el cargo típico de Fase 1 (0, sin snapshot). */
	private static DomicilioCalculado sinDomicilio() {
		return new DomicilioCalculado(0L, null, null);
	}

	/**
	 * El cálculo de domicilio para el panel de km, sin validar al cliente
	 * (ADR-055): el cliente todavía puede no estar elegido. {@code null} si
	 * no hay km; el modo {@code null} es recoger y entregar (ADR-056).
	 */
	public CalculadoraDomicilio.Resultado domicilioPrevisualizado(Long metros,
			ModoDomicilio modo) {
		return metros == null ? null
				: CalculadoraDomicilio.calcular(metros, modoEfectivo(modo), parametros());
	}

	/**
	 * El cargo por entrega (ADR-055, ADR-056 y ADR-058): con metros se
	 * valida que el cliente tenga <strong>dirección y teléfono de10
	 * dígitos</strong> —la entrega necesita a dónde llegar y cómo avisar— y
	 * se calcula con el modo elegido y los parámetros vigentes, guardando
	 * modo, factor, km, parámetros y desglose como snapshot para que una
	 * subida de gasolina posterior no altere la orden. Si faltan datos, el
	 * panel de domicilio los pide y se guardan ahí mismo (ADR-058).
	 */
	private DomicilioCalculado domicilioDe(Long metros, ModoDomicilio modo, Cliente cliente) {
		if (metros == null) {
			return sinDomicilio();
		}
		if (!cliente.listoParaDomicilio()) {
			throw new ReglaNegocioException(
					"Para enviar a domicilio, el cliente debe tener dirección y teléfono "
							+ "capturados.");
		}
		return calcularDomicilio(metros, modo);
	}

	/** El cargo sin validar al cliente (solo vista previa, ADR-055). */
	private DomicilioCalculado domicilioDe(Long metros, ModoDomicilio modo) {
		return metros == null ? sinDomicilio() : calcularDomicilio(metros, modo);
	}

	private DomicilioCalculado calcularDomicilio(long metros, ModoDomicilio modo) {
		CalculadoraDomicilio.Resultado resultado = CalculadoraDomicilio.calcular(metros,
				modoEfectivo(modo), parametros());
		return new DomicilioCalculado(resultado.costoCentavos(), metros,
				JsonCanonico.deMapa(CalculadoraDomicilio.snapshot(resultado)));
	}

	/** El modo elegido; sin elección explícita, recoger y entregar (§5.1.3). */
	private static ModoDomicilio modoEfectivo(ModoDomicilio modo) {
		return modo == null ? ModoDomicilio.COMPLETO : modo;
	}

	/** Los parámetros vigentes de la fórmula (plan §5.1.3, ADR-055). */
	private CalculadoraDomicilio.Parametros parametros() {
		return new CalculadoraDomicilio.Parametros(
				configuracionDomicilio.getRendimientoKmL(),
				configuracionDomicilio.getPrecioLitroCentavos(),
				configuracionDomicilio.getMargenPorCiento(),
				configuracionDomicilio.getMinimoCentavos());
	}

	/**
	 * Los ítems listos para insertar: snapshot de la línea, subtotal e IVA
	 * calculados y firma de autorización. Es el mismo camino para el alta —
	 * sin versión previa ({@code previos} vacío)— y para la edición.
	 */
	private static List<OrdenItem> aItems(long ordenId, List<LineaResuelta> resueltas,
			OrdenCalculada calculada, Usuario actor, Map<Integer, OrdenItem> previos,
			List<Long> ahorrosPorLinea) {
		List<OrdenItem> items = new ArrayList<>(resueltas.size());
		for (int i = 0; i < resueltas.size(); i++) {
			LineaResuelta resuelta = resueltas.get(i);
			LineaCalculada calculadaLinea = calculada.lineas().get(i);
			long ahorroLinea = ahorrosPorLinea.get(i);
			items.add(new OrdenItem(0, ordenId, i + 1,
					resuelta.solicitada().servicioId(), resuelta.solicitada().varianteId(),
					recortar(resuelta.solicitada().descripcion()),
					resuelta.solicitada().cantidad(),
					new Peso(resuelta.solicitada().pesoGramos()),
					calculadaLinea.pesoFacturable(), resuelta.solicitada().cargas(),
					precioUnitario(resuelta), resuelta.calculable().multiplicador(),
					calculadaLinea.subtotal(), calculadaLinea.iva(),
					ahorroLinea > 0, new Dinero(ahorroLinea), EstadoServicio.RECIBIDO,
					autorizadoPor(resuelta, previos.get(i + 1), calculadaLinea, actor),
					textoONulo(resuelta.solicitada().observaciones())));
		}
		return items;
	}

	/**
	 * Firma de autorización de la línea (ADR-051 y ADR-056): las líneas que
	 * requieren autorización conservan la firma previa cuando la edición no
	 * cambió lo que el administrador autoriza —el monto en precio variable—
	 * y vuelven a {@code NULL} cuando cambió o cuando la línea es nueva;
	 * las demás conservan su {@code autorizado_por} original cuando la línea
	 * coincide en posición, servicio y variante con la versión previa, y las
	 * nuevas se firman con quien crea o edita.
	 */
	private static Long autorizadoPor(LineaResuelta resuelta, OrdenItem previo,
			LineaCalculada calculadaLinea, Usuario actor) {
		boolean conservable = previo != null
				&& previo.servicioId() == resuelta.solicitada().servicioId()
				&& Objects.equals(previo.varianteId(), resuelta.solicitada().varianteId());
		if (resuelta.servicio().requiereAutorizacion()) {
			// ADR-056: editar una orden en EN_PROCESO sin tocar la costura
			// no debe reabrir una autorización ya dada —la cola de §10
			// también opera en EN_PROCESO—; el monto sí vuelve a la cola.
			if (!conservable || montoCambio(previo, resuelta, calculadaLinea)) {
				return null;
			}
			return previo.autorizadoPor();
		}
		if (conservable) {
			return previo.autorizadoPor();
		}
		return actor.id();
	}

	/**
	 * ¿Cambió lo que el administrador autoriza en la línea (ADR-056)? En
	 * precio variable —costura— es el monto capturado; en los demás tipos,
	 * el subtotal calculado de la línea.
	 */
	private static boolean montoCambio(OrdenItem previo, LineaResuelta resuelta,
			LineaCalculada calculadaLinea) {
		if (resuelta.servicio().tipo() == TipoCalculo.PRECIO_VARIABLE) {
			return previo.precioUnitario().centavos() != resuelta.solicitada().montoCentavos();
		}
		return previo.subtotal().centavos() != calculadaLinea.subtotal().centavos();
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
		datos.put("anticipo_centavos", orden.anticipo().centavos());
		datos.put("saldo_centavos", orden.saldo().centavos());
		datos.put("ahorro_promocion_centavos", orden.ahorro().centavos());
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
