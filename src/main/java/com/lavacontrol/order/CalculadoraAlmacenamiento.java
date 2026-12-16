package com.lavacontrol.order;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Cargo por almacenamiento de una orden completada (ADR-062): $2.00 por
 * día natural después de un plazo gratis de 15 días contados desde la
 * fecha de completado (zona del negocio). Ejemplo ancla: completada el
 * día 1 → el día 15 cuesta $0 y el día 16 cuesta $2.00 (1 día).
 * Domingo no altera el conteo: son días naturales corridos.
 */
public final class CalculadoraAlmacenamiento {

	/** Precio por día de almacenamiento, en centavos. */
	public static final long PRECIO_DIA_CENTAVOS = 200L;

	/** Días naturales gratis desde el completado (inclusive). */
	public static final int DIAS_GRATIS = 15;

	private CalculadoraAlmacenamiento() {
	}

	/** Días cobrables y monto del cargo calculado (sin persistir). */
	public record Cargo(int dias, long centavos) {
	}

	/**
	 * Cargo calculado hoy: solo si la orden está completada (hay
	 * {@code completadoAt}), no está cancelada ni entregada y el cargo no
	 * fue cancelado por el administrador.
	 */
	public static Cargo calcular(Instant completadoAt, LocalDate hoy, ZoneId zona,
			boolean cancelado, EstadoOrden estado) {
		if (completadoAt == null || cancelado || estado == EstadoOrden.CANCELADA
				|| estado == EstadoOrden.ENTREGADA) {
			return new Cargo(0, 0L);
		}
		LocalDate completado = completadoAt.atZone(zona).toLocalDate();
		long dias = Math.max(0, ChronoUnit.DAYS.between(completado, hoy) - (DIAS_GRATIS - 1));
		return new Cargo((int) dias, dias * PRECIO_DIA_CENTAVOS);
	}
}
