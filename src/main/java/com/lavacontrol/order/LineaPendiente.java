package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

import java.time.Instant;

/**
 * Fila de la cola de autorizaciones de costura (spec §10, UX §5.6): el folio
 * y el número de línea —nunca el id interno de {@code orden_item}— con el
 * cliente, la descripción, el monto capturado y la fecha de la orden, de más
 * antigua a más reciente y solo de órdenes en {@code RECIBIDA} o
 * {@code EN_PROCESO}. Solo trae líneas cuyo servicio requiere autorización y
 * que todavía no están firmadas.
 */
public record LineaPendiente(String folio, int linea, String clienteNombre,
		String clienteTelefono, String descripcion, Dinero monto, Instant fecha) {
}
