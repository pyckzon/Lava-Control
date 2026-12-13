package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

import java.util.List;

/**
 * Resultado del cálculo de la orden (spec §7.1 y §7.3): los subtotales de las
 * líneas sumados en {@code subtotal}; {@code total = subtotal − ahorro +
 * domicilio} —ambos en 0 durante Fase 1—; y {@code iva} calculado con
 * {@code roundHalfUp(total × 16, 116)}, informativo: los precios ya incluyen
 * el IVA y este monto <strong>no</strong> se suma al total (ADR-038).
 */
public record OrdenCalculada(
		List<LineaCalculada> lineas,
		Dinero subtotal,
		Dinero ahorro,
		Dinero domicilio,
		Dinero total,
		Dinero iva) {

	public OrdenCalculada {
		lineas = List.copyOf(lineas);
	}

}
