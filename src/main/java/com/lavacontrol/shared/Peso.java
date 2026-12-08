package com.lavacontrol.shared;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Peso en gramos enteros. Inmutable y sin {@code float}/{@code double}.
 */
public record Peso(long gramos) {

	public static final Peso CERO = new Peso(0);

	public Peso {
		if (gramos < 0) {
			throw new IllegalArgumentException("el peso no puede ser negativo: " + gramos + " g");
		}
	}

	/**
	 * Conversión exacta de kilogramos a gramos; admite hasta 3 decimales.
	 *
	 * @throws NullPointerException     si {@code kilogramos} es nulo
	 * @throws IllegalArgumentException si es negativo o tiene más de 3 decimales
	 */
	public static Peso deKilogramos(BigDecimal kilogramos) {
		Objects.requireNonNull(kilogramos, "los kilogramos no pueden ser nulos");
		if (kilogramos.signum() < 0) {
			throw new IllegalArgumentException("los kilogramos no pueden ser negativos: " + kilogramos);
		}
		BigDecimal normalizado = kilogramos.stripTrailingZeros();
		if (normalizado.scale() > 3) {
			throw new IllegalArgumentException(
					"los kilogramos deben tener como máximo 3 decimales: " + kilogramos);
		}
		try {
			return new Peso(normalizado.movePointRight(3).longValueExact());
		}
		catch (ArithmeticException ex) {
			throw new IllegalArgumentException("los kilogramos están fuera de rango: " + kilogramos, ex);
		}
	}

	/**
	 * Kilogramos con exactamente 3 decimales (por ejemplo {@code 6.200}).
	 */
	public BigDecimal aKilogramos() {
		return BigDecimal.valueOf(gramos, 3);
	}

	public Peso max(Peso otro) {
		Objects.requireNonNull(otro, "el peso a comparar no puede ser nulo");
		return gramos >= otro.gramos ? this : otro;
	}

	public boolean esCero() {
		return gramos == 0;
	}

}
