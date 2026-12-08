package com.lavacontrol.shared;

import java.util.Collection;
import java.util.Objects;

/**
 * Monto en centavos enteros. Inmutable y sin {@code float}/{@code double};
 * el formateo de pantalla vive fuera de este paquete.
 *
 * <p>Se permiten valores negativos para futuros reversos (Fase 2); las reglas
 * que prohíben montos negativos se aplican en cada caso de uso.</p>
 */
public record Dinero(long centavos) {

	public static final Dinero CERO = new Dinero(0);

	public boolean esNegativo() {
		return centavos < 0;
	}

	public boolean esCero() {
		return centavos == 0;
	}

	public Dinero mas(Dinero otro) {
		Objects.requireNonNull(otro, "el monto a sumar no puede ser nulo");
		return new Dinero(Math.addExact(centavos, otro.centavos));
	}

	public Dinero menos(Dinero otro) {
		Objects.requireNonNull(otro, "el monto a restar no puede ser nulo");
		return new Dinero(Math.subtractExact(centavos, otro.centavos));
	}

	public Dinero multiplicar(long factor) {
		return new Dinero(Math.multiplyExact(centavos, factor));
	}

	public int compararCon(Dinero otro) {
		Objects.requireNonNull(otro, "el monto a comparar no puede ser nulo");
		return Long.compare(centavos, otro.centavos);
	}

	/**
	 * Suma exacta de una colección de montos; vacía = {@link #CERO}.
	 */
	public static Dinero sumar(Collection<Dinero> montos) {
		Objects.requireNonNull(montos, "la colección de montos no puede ser nula");
		long total = 0L;
		for (Dinero monto : montos) {
			Objects.requireNonNull(monto, "la colección no puede contener montos nulos");
			total = Math.addExact(total, monto.centavos);
		}
		return new Dinero(total);
	}

	/**
	 * Redondeo mitad hacia arriba sobre enteros no negativos:
	 * {@code (n * 2 + d) / (d * 2)} (división entera).
	 *
	 * @param numerador   valor no negativo
	 * @param denominador debe ser mayor que cero
	 * @return el cociente redondeado a la unidad
	 * @throws IllegalArgumentException si {@code numerador < 0} o {@code denominador <= 0}
	 * @throws ArithmeticException     si la operación desborda {@code long}
	 */
	public static long redondearMitadArriba(long numerador, long denominador) {
		if (numerador < 0) {
			throw new IllegalArgumentException("el numerador no puede ser negativo: " + numerador);
		}
		if (denominador <= 0) {
			throw new IllegalArgumentException("el denominador debe ser mayor que cero: " + denominador);
		}
		long numeradorDoble = Math.multiplyExact(numerador, 2L);
		long denominadorDoble = Math.multiplyExact(denominador, 2L);
		return Math.addExact(numeradorDoble, denominador) / denominadorDoble;
	}

}
