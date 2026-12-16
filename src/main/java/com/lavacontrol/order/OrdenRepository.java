package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

import java.util.List;
import java.util.Optional;

/**
 * Acceso a {@code orden}, {@code orden_item} y {@code secuencia_folio}:
 * SQL explícito con {@code JdbcClient}, sin ORM.
 */
public interface OrdenRepository {

	/**
	 * UPSERT de la secuencia anual de folios (spec §8): toma el turno del año
	 * y devuelve el número asignado. Se ejecuta dentro de la transacción de
	 * creación, así que un fallo posterior también lo revierte.
	 */
	int siguienteNumeroDeFolio(int anio);

	/**
	 * Inserta la orden sin id (0) ni ítems y devuelve el id que asigna la
	 * base. Los importes ya vienen calculados y validados por el servicio.
	 */
	long insertar(Orden orden);

	/**
	 * Inserta un ítem con {@code ordenId} ya resuelto; el id lo asigna la
	 * base ({@code id = 0} en la entrada).
	 */
	void insertarItem(OrdenItem item);

	/** La orden por su folio con sus ítems en orden de línea. */
	Optional<Orden> porFolio(String folio);

	/**
	 * El folio de la orden por su id; vacío si no existe. Lo usa
	 * {@code OrdenTicketDocFactory} para responder a
	 * {@link com.lavacontrol.ticket.TicketDocuments#folioDe(long)} sin que
	 * el módulo de tickets lea la tabla {@code orden} (ADR-053).
	 */
	Optional<String> folioDe(long ordenId);

	/**
	 * Cambia el estado y la marca de actualización con <strong>bloqueo
	 * optimista</strong>: solo actualiza si la {@code version} leída coincide
	 * con la guardada. Devuelve las filas afectadas; 0 significa que otra
	 * transacción cambió la orden entre la lectura y la escritura.
	 */
	int actualizarEstado(long ordenId, EstadoOrden estado, long actualizadoAt, int versionEsperada);

	/** Si existe alguna línea con {@code autorizado_por IS NULL} (spec §10). */
	boolean lineasPendientesDeAutorizacion(long ordenId);

	/**
	 * Si existe un secado «por pesar en seco»: línea de {@code SECADO} con
	 * peso 0 y subtotal 0 (ADR-056). Bloquea {@code EN_PROCESO → LISTA}.
	 */
	boolean secadoPendiente(long ordenId);

	/**
	 * Órdenes que coinciden con la búsqueda, de más reciente a más antigua,
	 * con su cliente y su aviso de costura pendiente ya resueltos en la misma
	 * consulta. Todos los criterios son opcionales (vacío o {@code null} =
	 * sin filtro): folio exacto, texto de cliente —nombre y teléfono
	 * normalizados, comparación literal con {@code instr()}, igual que la
	 * búsqueda de clientes—, estado y rango de creación en milisegundos UTC.
	 * Los predicados extra de la Tanda B ({@code secadoPendiente} /
	 * {@code costuraPendiente}) son EXISTS sobre ítems en la misma consulta,
	 * sin duplicar filas. Se limita a {@code limite} filas (la pantalla usa 50).
	 */
	List<OrdenEnLista> buscar(String folio, String nombreNormalizado,
			String digitosTelefono, EstadoOrden estado, Long creadoDesde, Long creadoHasta,
			boolean secadoPendiente, boolean costuraPendiente, int limite);

	/** Conteos del Panel: órdenes de hoy por estado y pendientes de trabajo. */
	record Conteos(int ordenesHoy, int recibidasHoy, int enProcesoHoy, int listasHoy,
			int secadosPorPesar, int costurasPorAutorizar, int pagadasHoy,
			int pendientesPagoHoy) {
	}

	/**
	 * Órdenes vivas de lavado creadas en el rango dado (fecha por defecto,
	 * ADR-061): estado RECIBIDA/EN_PROCESO, creadas hoy en la zona del
	 * negocio y con al menos una línea de servicio {@code LAVADO} o
	 * {@code EXPRESS}. Planchado, tintorería y costura no cuentan.
	 */
	long contarVivasDeLavado(long desdeMillis, long hastaMillis);

	/**
	 * Conteos agregados del Panel del día en una sola consulta: totales de
	 * hoy por estado contra el rango [desde, hasta) de la fecha del
	 * negocio, órdenes con secado «por pesar» (todos los días, trabajo
	 * pendiente) y líneas de costura en la cola de autorizaciones.
	 */
	Conteos conteosPanel(long desdeMillis, long hastaMillis);

	/**
	 * Líneas pendientes de autorización de costura (spec §10): las de
	 * servicios con {@code requiere_autorizacion}, de órdenes en
	 * {@code RECIBIDA} o {@code EN_PROCESO} y con {@code autorizado_por IS NULL},
	 * con su folio y cliente resueltos, de más antigua a más reciente y como
	 * máximo {@code limite} filas.
	 */
	List<LineaPendiente> pendientesDeAutorizacion(int limite);

	/**
	 * Borra todos los ítems de una orden: la edición de líneas los reemplaza
	 * completos en la misma transacción.
	 */
	void borrarItems(long ordenId);

	/**
	 * Firma una línea pendiente como autorizada. Devuelve las filas afectadas;
	 * 0 significa que ya no estaba pendiente (alguien la autorizó primero).
	 */
	int autorizarLinea(long itemId, long usuarioId);

	/**
	 * Actualiza totales, marca de tiempo y versión con <strong>bloqueo
	 * optimista</strong>: solo si la versión leída sigue vigente. Devuelve las
	 * filas afectadas (0 = conflicto).
	 */
	int actualizarTotales(long ordenId, Dinero subtotal, Dinero iva, Dinero total, Dinero saldo,
			long actualizadoAt, int versionEsperada);

	/**
	 * Actualiza totales con anticipo y promoción (Fase 2): mismo bloqueo
	 * optimista que {@link #actualizarTotales}, fijando además
	 * {@code anticipo_centavos}, {@code promocion_id} y el ahorro.
	 */
	int actualizarTotalesConPago(long ordenId, Dinero subtotal, Dinero iva, Dinero total,
			Dinero anticipo, Dinero saldo, Long promocionId, Dinero ahorroPromocion,
			long actualizadoAt, int versionEsperada);

	/**
	 * Actualiza el cargo de domicilio de la orden —metros, snapshot interno y
	 * centavos (ADR-055)—; sin chequeo de versión, que lo hace
	 * {@link #actualizarTotales} en la misma transacción.
	 */
	int actualizarDomicilio(long ordenId, Dinero domicilio, Long domicilioMetros,
			String domicilioDetalle);

	/** Avanza el estado granular de un ítem (sin chequeo de versión). */
	int actualizarEstadoItem(long itemId, EstadoServicio estado);

	/**
	 * Pasa la orden a LISTA fijando {@code completado_at} (bloqueo
	 * optimista): nace el conteo de almacenamiento de ADR-062.
	 */
	int fijarCompletada(long ordenId, long completadoAtMillis, int versionEsperada);

	/**
	 * Persiste o cancela el cargo de almacenamiento (ADR-062) con el saldo
	 * ya recalculado (bloqueo optimista).
	 */
	int actualizarAlmacenamiento(long ordenId, Dinero centavos, int dias, boolean cancelado,
			Dinero saldoNuevo, long actualizadoAt, int versionEsperada);

}
