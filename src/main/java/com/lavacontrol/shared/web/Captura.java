package com.lavacontrol.shared.web;

import com.lavacontrol.shared.Peso;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Captura de montos y pesos compartida por las pantallas (revisión L3): la
 * misma gramática en el catálogo y en la nota —{@code $} opcional, comas de
 * miles y hasta 2 decimales para montos; hasta 3 decimales exactos para kilos,
 * que se convierten delegando en {@link Peso#deKilogramos(BigDecimal)}.
 *
 * <p>Este paquete solo decide <em>cómo se lee</em> lo tecleado y clasifica el
 * fallo. El texto de error de cada pantalla y sus reglas siguen siendo de esa
 * pantalla: aquí no se traduce nada al usuario.</p>
 */
public final class Captura {

	/** Por qué no se pudo convertir lo capturado. */
	public enum Fallo {

		/** Conversión exacta. */
		NINGUNO,
		/** No había dato: cada pantalla decide si es vacío o cero. */
		SIN_DATO,
		/** Hay símbolos que no forman un número. */
		NO_NUMERICO,
		/** Número con más decimales de los que admite. */
		DECIMALES,
		/**
		 * Número negativo. El valor se devuelve igual para que el dominio sea
		 * quien diga que no puede ser menor que cero.
		 */
		NEGATIVO,
		/** Fuera del rango de enteros que se puede guardar. */
		RANGO

	}

	/** Lo capturado y, si lo hubo, por qué no se pudo convertir. */
	public record Resultado(long valor, Fallo fallo) {

		/** No había nada escrito. */
		public boolean sinDato() {
			return fallo == Fallo.SIN_DATO;
		}

		/** Conversión exacta, sin reparos. */
		public boolean valido() {
			return fallo == Fallo.NINGUNO;
		}

	}

	/** {@code 20} · {@code 20.00} · {@code $20.00} · {@code 1,234.56}. */
	private static final Pattern MONTO = Pattern
		.compile("([+-]?(?:\\d{1,3}(?:,\\d{3})+|\\d+))(?:\\.(\\d+))?");

	/** La misma forma para kilos; cuántos decimales se revisa aparte. */
	private static final Pattern KILO = Pattern.compile("([+-]?\\d+)(?:\\.(\\d+))?");

	private Captura() {
	}

	/**
	 * Pesos capturados → centavos enteros.
	 *
	 * @return el valor convertido (negativo si lo capturado era negativo) o
	 *         cero con el {@link Fallo} que corresponde
	 */
	public static Resultado aCentavos(String texto) {
		String limpio = normalizar(texto);
		if (limpio.isEmpty()) {
			return new Resultado(0, Fallo.SIN_DATO);
		}
		String sinSimbolo = limpio.startsWith("$") ? limpio.substring(1).trim() : limpio;
		Matcher capturado = MONTO.matcher(sinSimbolo);
		if (!capturado.matches()) {
			return new Resultado(0, Fallo.NO_NUMERICO);
		}
		if (decimalesDe(capturado) > 2) {
			return new Resultado(0, Fallo.DECIMALES);
		}
		return convertir(new BigDecimal(sinSimbolo.replace(",", "")), 2);
	}

	/**
	 * Kilos capturados → gramos enteros, con máximo 3 decimales exactos. La
	 * conversión positiva la hace {@link Peso#deKilogramos(BigDecimal)}, que es
	 * quien define el límite del dominio.
	 *
	 * @return el valor convertido (negativo si lo capturado era negativo) o
	 *         cero con el {@link Fallo} que corresponde
	 */
	public static Resultado aGramos(String texto) {
		String limpio = normalizar(texto);
		if (limpio.isEmpty()) {
			return new Resultado(0, Fallo.SIN_DATO);
		}
		Matcher capturado = KILO.matcher(limpio);
		if (!capturado.matches()) {
			return new Resultado(0, Fallo.NO_NUMERICO);
		}
		if (decimalesDe(capturado) > 3) {
			return new Resultado(0, Fallo.DECIMALES);
		}
		BigDecimal kilos = new BigDecimal(limpio);
		if (kilos.signum() < 0) {
			return convertir(kilos, 3);
		}
		try {
			return new Resultado(Peso.deKilogramos(kilos).gramos(), Fallo.NINGUNO);
		}
		catch (IllegalArgumentException e) {
			return new Resultado(0, Fallo.RANGO);
		}
	}

	private static Resultado convertir(BigDecimal valor, int decimales) {
		try {
			long enteros = valor.movePointRight(decimales).longValueExact();
			return new Resultado(enteros, enteros < 0 ? Fallo.NEGATIVO : Fallo.NINGUNO);
		}
		catch (ArithmeticException e) {
			return new Resultado(0, Fallo.RANGO);
		}
	}

	private static int decimalesDe(Matcher capturado) {
		return capturado.group(2) == null ? 0 : capturado.group(2).length();
	}

	private static String normalizar(String texto) {
		return texto == null ? "" : texto.trim();
	}

}
