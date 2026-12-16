package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

import java.time.Instant;
import java.util.Objects;

/**
 * Pago registrado e inmutable de una orden (tabla {@code pago}, V10): solo
 * se inserta; correcciones posteriores son nuevos pagos o quedan fuera de
 * la app. {@code recibido}/{@code cambio} solo existen en efectivo.
 */
public record Pago(long id, long ordenId, Dinero monto, MetodoPago metodo,
		String referencia, Dinero recibido, Dinero cambio, long creadoPor, Instant creadoAt) {

	public Pago {
		Objects.requireNonNull(monto, "el monto no puede ser nulo");
		Objects.requireNonNull(metodo, "el método no puede ser nulo");
		Objects.requireNonNull(creadoAt, "creado_at no puede ser nulo");
	}
}
