package com.lavacontrol.order;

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
	 * Cambia el estado y la marca de actualización con <strong>bloqueo
	 * optimista</strong>: solo actualiza si la {@code version} leída coincide
	 * con la guardada. Devuelve las filas afectadas; 0 significa que otra
	 * transacción cambió la orden entre la lectura y la escritura.
	 */
	int actualizarEstado(long ordenId, EstadoOrden estado, long actualizadoAt, int versionEsperada);

	/** Si existe alguna línea con {@code autorizado_por IS NULL} (spec §10). */
	boolean lineasPendientesDeAutorizacion(long ordenId);

}
