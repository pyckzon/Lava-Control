package com.lavacontrol.ticket;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.Reloj;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Cola de impresión idempotente (spec §11.4 y ADR-040):
 *
 * <ul>
 *   <li><strong>Encolar en la transacción del llamador:</strong> las tres
 *       copias originales entran como {@code PENDIENTE} junto con la orden,
 *       la última autorización de costura o la edición que deja la orden sin
 *       pendientes; repetir no duplica, porque el índice
 *       {@code ux_ticket_original} solo admite una original por (orden,
 *       copia).</li>
 *   <li><strong>Procesar después del commit:</strong> cada trabajo se reclama
 *       con un {@code UPDATE} condicional ({@code PENDIENTE → EN_PROCESO}),
 *       se imprime <em>fuera</em> de la transacción —no se debe retener el
 *       candado de la base durante la impresión— y el cambio de estado con su
 *       auditoría ({@code TICKET_IMPRESO}/{@code TICKET_FALLIDO}) se confirma
 *       juntos en otra transacción. Si la confirmación no toma exactamente
 *       una fila, se registra y <strong>no</strong> se audita: el estado y la
 *       cadena nunca divergen; si el trabajo ya salió pero no se pudo marcar,
 *       queda {@code EN_PROCESO} y lo recupera la limpieza de huérfanos.</li>
 *   <li><strong>Sin reintento infinito:</strong> un trabajo fallido queda
 *       {@code FALLIDO} y solo sale por reimpresión. Al procesar —y al
 *       arrancar—, todo {@code EN_PROCESO} reclamado hace más de 2 minutos es
 *       un proceso muerto a mitad de impresión: pasa a {@code FALLIDO} —con
 *       actor nulo y motivo explícito— y se ofrece reimprimir (§11.4,
 *       criterio 12 de §16.5).</li>
 * </ul>
 *
 * <p>La cola no conoce {@code order}: pide el documento y el folio por
 * {@link TicketDocuments} —interfaces propias que implementa {@code order}—
 * y nunca lee la tabla {@code orden} (ADR-053).</p>
 */
@Service
public class ColaImpresion {

	static final String ENTIDAD = "TICKET";

	private static final Logger BITACORA = LoggerFactory.getLogger(ColaImpresion.class);

	/** Reclamo con más de 2 minutos = el proceso murió (spec §11.4). */
	private static final long HUERFANO_MS = 2 * 60 * 1000;

	/** Motivo de la recuperación de huérfanos, para la auditoría (§11.4). */
	private static final String MOTIVO_HUERFANO = "Proceso interrumpido.";

	private final TrabajoImpresionRepository trabajos;
	private final TicketDocuments documentos;
	private final TicketPrinter impresora;
	private final AuditoriaService auditoria;
	private final Reloj reloj;
	private final TransactionTemplate transaccion;

	public ColaImpresion(TrabajoImpresionRepository trabajos, TicketDocuments documentos,
			TicketPrinter impresora, AuditoriaService auditoria, Reloj reloj,
			PlatformTransactionManager gestor) {
		this.trabajos = Objects.requireNonNull(trabajos, "el repositorio no puede ser nulo");
		this.documentos = Objects.requireNonNull(documentos, "el documento no puede ser nulo");
		this.impresora = Objects.requireNonNull(impresora, "la impresora no puede ser nula");
		this.auditoria = Objects.requireNonNull(auditoria, "la auditoría no puede ser nula");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
		Objects.requireNonNull(gestor, "el gestor de transacciones no puede ser nulo");
		this.transaccion = new TransactionTemplate(gestor);
	}

	// ------------------------------------------------------------- encolado

	/**
	 * Encola las tres copias originales como {@code PENDIENTE}, dentro de la
	 * transacción del llamador (spec §11.4). Es idempotente: las que ya
	 * existen se dejan como están —el índice {@code ux_ticket_original} es la
	 * garantía—, por eso el alta, la última autorización y la edición pueden
	 * llamarlo sin riesgo de duplicar.
	 *
	 * <p>La edición <strong>sí</strong> encola cuando deja la orden sin
	 * pendientes; lo que no puede es reemplazar originales ya impresos: un
	 * ticket en el papel conserva lo que salió y la vía para reflejar cambios
	 * es la reimpresión.</p>
	 */
	public void encolar(long ordenId, long usuarioId) {
		long creadoAt = reloj.ahora().toEpochMilli();
		transaccion.execute(s -> {
			trabajos.insertarOriginales(ordenId, usuarioId, creadoAt);
			return null;
		});
	}

	/**
	 * Reimprime una copia (spec §11.4 y plan §5.8): crea un trabajo nuevo
	 * referenciado al último de esa copia —nunca toca los originales— y lo
	 * audita como {@code TICKET_REIMPRESO}. Solo se permite si el último
	 * trabajo de la copia quedó {@code IMPRESO} o {@code FALLIDO}.
	 */
	public void reimprimir(long ordenId, String folio, TicketCopy copia, long usuarioId) {
		long creadoAt = reloj.ahora().toEpochMilli();
		transaccion.execute(s -> {
			TrabajoImpresion ultimo = trabajos.ultimoDe(ordenId, copia)
				.orElseThrow(() -> new ReglaNegocioException(
						"La orden " + folio + " no tiene copias " + copia.name()
								+ " para reimprimir."));
			if (!ultimo.estado().esImprimible()) {
				throw new ReglaNegocioException("La copia " + copia.name()
						+ " no se puede reimprimir ahora: su último trabajo está "
						+ ultimo.estado().name() + ".");
			}
			long id = trabajos.insertarReimpresion(ordenId, copia, ultimo.id(), usuarioId,
					creadoAt);
			Map<String, Object> datos = new LinkedHashMap<>();
			datos.put("copia", copia.name());
			datos.put("trabajo_id", id);
			datos.put("reimpresion_de", ultimo.id());
			auditoria.registrar(ENTIDAD, folio, "TICKET_REIMPRESO", usuarioId, null, datos);
			return null;
		});
	}

	/**
	 * Reimprime en una acción todas las copias elegibles (Tanda B): en una
	 * sola transacción inserta la reimpresión de cada copia cuyo último
	 * trabajo quedó IMPRESO o FALLIDO y la audita; las no elegibles se
	 * omiten sin error. Devuelve cuántas copias se reimprimieron.
	 */
	public int reimprimirElegibles(long ordenId, String folio, long usuarioId) {
		long creadoAt = reloj.ahora().toEpochMilli();
		Integer total = transaccion.execute(s -> {
			int reimpresas = 0;
			for (TicketCopy copia : TicketCopy.values()) {
				Optional<TrabajoImpresion> ultimo = trabajos.ultimoDe(ordenId, copia);
				if (ultimo.isEmpty() || !ultimo.get().estado().esImprimible()) {
					continue;
				}
				long id = trabajos.insertarReimpresion(ordenId, copia, ultimo.get().id(),
						usuarioId, creadoAt);
				Map<String, Object> datos = new LinkedHashMap<>();
				datos.put("copia", copia.name());
				datos.put("trabajo_id", id);
				datos.put("reimpresion_de", ultimo.get().id());
				auditoria.registrar(ENTIDAD, folio, "TICKET_REIMPRESO", usuarioId, null, datos);
				reimpresas++;
			}
			return reimpresas;
		});
		return total == null ? 0 : total;
	}

	/** Conteo + primer folio con tickets fallidos o desactualizados (Panel). */
	public TrabajoImpresionRepository.Problemas problemas() {
		return trabajos.problemasDeTicket();
	}

	// ------------------------------------------------------------ procesado

	/**
	 * Drena la cola: primero recupera los huérfanos y luego imprime <strong>
	 * todas</strong> las {@code PENDIENTE} —sin tope artificial: cada trabajo
	 * se intenta una vez por pasada y termina en {@code IMPRESO} o
	 * {@code FALLIDO}, así que la pasada deja la cola vacía—. Cada trabajo
	 * reclama, imprime y confirma su estado con la auditoría en su propia
	 * transacción.
	 */
	public void procesarPendientes() {
		recuperarHuerfanos();
		for (TrabajoImpresion trabajo : trabajos.pendientes()) {
			procesar(trabajo.id());
		}
	}

	/**
	 * Recupera los {@code EN_PROCESO} reclamados antes del corte de 2
	 * minutos: el proceso murió a mitad de la impresión, así que el trabajo
	 * queda {@code FALLIDO} —auditado con actor nulo, porque no hay usuario
	 * detrás de la recuperación, y el motivo explícito— y reimprimible. Los
	 * reclamados hace menos de 2 minutos se dejan intactos (todavía podrían
	 * estar imprimiendo).
	 *
	 * <p>Primero consulta los {@code EN_PROCESO} y solo lee el reloj si hay
	 * algo que recuperar: el arranque con la base vacía no lo toca.</p>
	 *
	 * @return cuántos huérfanos se recuperaron
	 */
	public int recuperarHuerfanos() {
		Integer recuperados = transaccion.execute(s -> {
			List<TrabajoImpresion> enProceso = trabajos.enProceso();
			if (enProceso.isEmpty()) {
				return 0;
			}
			long corte = reloj.ahora().toEpochMilli() - HUERFANO_MS;
			int total = 0;
			for (TrabajoImpresion trabajo : enProceso) {
				if (trabajo.claimadoAt() == null
						|| trabajo.claimadoAt().toEpochMilli() >= corte) {
					continue;
				}
				int filas = trabajos.marcarFallido(trabajo.id());
				if (filas != 1) {
					// Estado ajeno: se registra y NO se audita (M-1), para
					// que la cadena nunca diga algo distinto de la base.
					BITACORA.warn("El trabajo {} ya no estaba EN_PROCESO al recuperarlo: "
							+ "no se audita el huérfano.", trabajo.id());
					continue;
				}
				auditoria.registrar(ENTIDAD,
						documentos.folioDe(trabajo.ordenId())
							.orElseThrow(() -> new NoEncontradoException("Orden no encontrada.")),
						"TICKET_FALLIDO", null, null,
						datos(trabajo, "FALLIDO", MOTIVO_HUERFANO));
				total++;
			}
			return total;
		});
		return recuperados == null ? 0 : recuperados;
	}

	/**
	 * Al arrancar: recupera huérfanos y drena lo que haya quedado
	 * {@code PENDIENTE} de un corte anterior (spec §11.4). Un fallo aquí no
	 * impide que la aplicación arranque: los trabajos siguen en la cola.
	 */
	@EventListener(ApplicationReadyEvent.class)
	public void arrancar() {
		try {
			procesarPendientes();
		}
		catch (RuntimeException ex) {
			BITACORA.error("La cola de tickets no pudo procesar al arrancar", ex);
		}
	}

	/**
	 * Un trabajo: reclama con {@code UPDATE} condicional —si no actualiza
	 * filas, otro proceso lo tomó y no se imprime— e imprime <em>sin</em>
	 * transacción abierta. El {@code try/catch} de impresión abarca
	 * <strong>solo</strong> {@code impresora.print}: un fallo de impresión
	 * marca {@code FALLIDO} con su auditoría; un fallo al confirmar
	 * {@code IMPRESO} después de imprimir <strong>no</strong> marca FALLIDO
	 * ni audita fallo (el trabajo queda {@code EN_PROCESO} y lo recupera la
	 * limpieza de huérfanos).
	 */
	private void procesar(long trabajoId) {
		Optional<TrabajoImpresion> reclamado = transaccion.execute(s -> {
			if (trabajos.reclamar(trabajoId, reloj.ahora().toEpochMilli()) != 1) {
				return Optional.empty();
			}
			return trabajos.porId(trabajoId);
		});
		if (reclamado == null || reclamado.isEmpty()) {
			return;
		}
		TrabajoImpresion trabajo = reclamado.get();
		String folio = documentos.folioDe(trabajo.ordenId())
			.orElseThrow(() -> new NoEncontradoException("Orden no encontrada."));

		TicketDoc documento = construir(trabajo, folio);
		try {
			impresora.print(documento, trabajo.copia());
		}
		catch (TicketPrintException ex) {
			BITACORA.warn("Fallo al imprimir {} de {}: {}", trabajo.copia(), folio,
					ex.toString());
			marcarFallido(trabajo, folio, ex.getMessage(), trabajo.usuarioId());
			return;
		}

		try {
			long impresoAt = reloj.ahora().toEpochMilli();
			transaccion.execute(s -> {
				int filas = trabajos.marcarImpreso(trabajo.id(), impresoAt);
				if (filas != 1) {
					BITACORA.warn("El trabajo {} de {} ya no estaba EN_PROCESO al confirmar "
							+ "la impresión: no se audita.", trabajo.id(), folio);
					return null;
				}
				auditoria.registrar(ENTIDAD, folio, "TICKET_IMPRESO", trabajo.usuarioId(), null,
						datos(trabajo, "IMPRESO", null));
				return null;
			});
		}
		catch (RuntimeException ex) {
			// Salió impreso pero no se pudo confirmar: jamás marcar FALLIDO
			// ni auditar un fallo que no pasó; queda EN_PROCESO y la
			// recuperación de huérfanos lo pondrá en FALLIDO más tarde.
			BITACORA.error("El trabajo {} de {} salió impreso pero no se pudo marcar: "
					+ "queda EN_PROCESO hasta la recuperación de huérfanos.", trabajo.id(),
					folio, ex);
		}
	}

	/** {@code EN_PROCESO → FALLIDO} con su auditoría, verificando la fila. */
	private void marcarFallido(TrabajoImpresion trabajo, String folio, String motivo,
			Long actorId) {
		try {
			transaccion.execute(s -> {
				int filas = trabajos.marcarFallido(trabajo.id());
				if (filas != 1) {
					BITACORA.warn("El trabajo {} de {} ya no estaba EN_PROCESO al marcarlo "
							+ "FALLIDO: no se audita.", trabajo.id(), folio);
					return null;
				}
				auditoria.registrar(ENTIDAD, folio, "TICKET_FALLIDO", actorId, null,
						datos(trabajo, "FALLIDO", motivo));
				return null;
			});
		}
		catch (RuntimeException ex) {
			BITACORA.error("No se pudo marcar FALLIDO el trabajo {} de {}: queda EN_PROCESO "
					+ "hasta la recuperación de huérfanos.", trabajo.id(), folio, ex);
		}
	}

	/** El documento por folio; una reimpresión lleva etiqueta y número (§5.8). */
	private TicketDoc construir(TrabajoImpresion trabajo, String folio) {
		TicketDoc documento = documentos.documentoPorFolio(folio);
		if (trabajo.reimpresionDe() == null) {
			return documento;
		}
		long numero = trabajos.reimpresionesHasta(trabajo.id());
		return documento.conReimpresion("REIMPRESIÓN N.º " + numero, (int) numero);
	}

	// -------------------------------------------------------------- lecturas

	/** Todos los trabajos de la orden (originales y reimpresiones), por id. */
	public List<TrabajoImpresion> trabajosDe(long ordenId) {
		return trabajos.todosDe(ordenId);
	}

	private static Map<String, Object> datos(TrabajoImpresion trabajo, String estado,
			String motivo) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("copia", trabajo.copia().name());
		datos.put("trabajo_id", trabajo.id());
		datos.put("estado", estado);
		datos.put("intentos", trabajo.intentos());
		datos.put("reimpresion_de", trabajo.reimpresionDe());
		if (motivo != null) {
			datos.put("motivo", motivo);
		}
		return datos;
	}

}
