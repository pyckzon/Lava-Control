package com.lavacontrol.order;

/**
 * Guardas de la orden que la máquina de estados exige para cada transición
 * (spec §9): el servicio las carga de la base —líneas pendientes de
 * autorización, existencia de ítems y saldo— y se las pasa a
 * {@link EstadoOrden#exigirTransicion}.
 *
 * @param pendientesAutorizacion si existe alguna línea con {@code autorizado_por}
 *                               {@code NULL} (costura sin autorizar, §10)
 * @param tieneItems             si la orden tiene al menos una línea
 * @param saldoCentavos          saldo de la orden; en Fase 1 es {@code total}
 */
public record GuardasOrden(boolean pendientesAutorizacion, boolean tieneItems,
		long saldoCentavos) {
}
