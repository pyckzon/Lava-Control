package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.TramoService;
import com.lavacontrol.shared.web.Captura;
import com.lavacontrol.shared.web.Formato;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enlace web del catálogo (reporte UX de la captura): la pantalla captura en
 * <strong>pesos</strong> y en <strong>kilos</strong>, y el dominio guarda
 * centavos y gramos enteros (spec §3 y §5.4). La lectura de lo tecleado la
 * hace {@link Captura} —la misma gramática que usa la nota— y aquí se decide
 * <em>qué mensaje pinta cada campo</em>; {@link com.lavacontrol.catalogo.CatalogoService}
 * y {@link TramoService} siguen validando enteros y no cambian ni sus rangos
 * ni sus claves de error.
 *
 * <p>Reglas de captura:</p>
 *
 * <ul>
 *   <li>Montos: {@code 20}, {@code 20.00}, {@code $20.00} y comas de miles
 *       ({@code 1,234.56}) se convierten a centavos. Más de 2 decimales o
 *       texto sin número → error junto al campo, <strong>sin guardar y sin
 *       redondear</strong>.</li>
 *   <li>Kilos: máximo 3 decimales exactos ({@code 5} o {@code 4.750}); si no,
 *       error junto al campo.</li>
 *   <li>Vacío → cadena vacía: la obligatoriedad la decide el servicio, con la
 *       misma clave de error de siempre.</li>
 *   <li>Un número negativo pasa tal cual: quien dice que no puede ser menor
 *       que cero es el dominio.</li>
 * </ul>
 */
public final class CapturaPesos {

	/** Precio con más de 2 decimales o sin número. */
	public static final String MONTO_INVALIDO =
			"Escriba el precio con máximo 2 decimales. Ejemplo: 20.00";

	/** Igual que {@link #MONTO_INVALIDO}, para los campos que no son precio. */
	public static final String MONTO_INVALIDO_NEUTRO =
			"Escriba el monto con máximo 2 decimales. Ejemplo: 20.00";

	/** Monto demasiado grande para caber en lo que guarda el dominio. */
	public static final String MONTO_FUERA_DE_RANGO = "Escriba un monto menor.";

	/** Kilos con más de 3 decimales o sin número. */
	public static final String KILOS_INVALIDOS =
			"Escriba los kilos con máximo 3 decimales. Ejemplo: 5 o 4.750";

	/** Instancia para plantillas ({@code ${captura.monto(...)}}). */
	public static final CapturaPesos INSTANCIA = new CapturaPesos();

	/**
	 * Cualquier mensaje de rango del dominio en centavos, p. ej.
	 * «El precio debe estar entre 0 y 100000 centavos.»: se toma el sujeto y
	 * el tope tal como los escribió el dominio y se dicen en pesos, con las
	 * dos cotas. Así no se copia el texto de cada campo ni se filtra la
	 * palabra interna si algún día aparece un campo nuevo (revisión L1/L2).
	 */
	private static final Pattern RANGO_EN_CENTAVOS = Pattern
		.compile("(.+) debe estar entre 0 y (\\d+) centavos\\.");

	/** La misma regla, dicha en pesos para quien captura. */
	private static final String TABLA_EN_PESOS =
			"Complete los 12 precios. Cada uno debe ser mayor que cero.";

	private static final Formato FORMATO = new Formato();

	private CapturaPesos() {
	}

	// ------------------------------------------------- captura → enteros

	/**
	 * Pesos capturados de un <strong>precio</strong> → centavos enteros como
	 * texto.
	 *
	 * @param texto   lo que escribió el administrador
	 * @param clave   clave de error del campo (las mismas del servicio)
	 * @param errores mapa donde se anota el error si la captura no es válida
	 * @return los centavos como texto, o vacío si no hay dato; {@code null} si
	 *         la captura es inválida (ya quedó anotada en {@code errores})
	 */
	public String aCentavosPrecio(String texto, String clave, Map<String, String> errores) {
		return aTexto(Captura.aCentavos(texto), clave, MONTO_INVALIDO, errores);
	}

	/**
	 * Pesos capturados de un <strong>monto</strong> (comisión, mínimo de
	 * cobro) → centavos enteros como texto, con mensaje neutro (revisión L4).
	 */
	public String aCentavosMonto(String texto, String clave, Map<String, String> errores) {
		return aTexto(Captura.aCentavos(texto), clave, MONTO_INVALIDO_NEUTRO, errores);
	}

	/**
	 * Kilos capturados → gramos enteros como texto, con máximo 3 decimales
	 * exactos.
	 *
	 * @return los gramos como texto, vacío si no hay dato, o {@code null} si
	 *         la captura es inválida (el error ya quedó en {@code errores})
	 */
	public String aGramos(String texto, String clave, Map<String, String> errores) {
		Captura.Resultado capturado = Captura.aGramos(texto);
		if (capturado.sinDato()) {
			return "";
		}
		if (capturado.fallo() == Captura.Fallo.NEGATIVO
				|| capturado.fallo() == Captura.Fallo.NINGUNO) {
			return Long.toString(capturado.valor());
		}
		errores.put(clave, KILOS_INVALIDOS);
		return null;
	}

	private static String aTexto(Captura.Resultado capturado, String clave,
			String mensajeDeFormato, Map<String, String> errores) {
		return switch (capturado.fallo()) {
			case SIN_DATO -> "";
			case NO_NUMERICO, DECIMALES -> {
				errores.put(clave, mensajeDeFormato);
				yield null;
			}
			case RANGO -> {
				errores.put(clave, MONTO_FUERA_DE_RANGO);
				yield null;
			}
			// NINGUNO y NEGATIVO pasan tal cual: el dominio es quien rechaza
			// lo negativo con su propio mensaje.
			default -> Long.toString(capturado.valor());
		};
	}

	// ------------------------------------------------- enteros → captura

	/** Centavos enteros → texto del campo: {@code 1500 → 15.00}. */
	public String monto(long centavos) {
		long absoluto = Math.abs(centavos);
		long decimales = absoluto % 100;
		return (centavos < 0 ? "-" : "") + (absoluto / 100) + "."
				+ (decimales < 10 ? "0" : "") + decimales;
	}

	/** Gramos enteros → texto del campo: {@code 5000 → 5} y {@code 4750 → 4.750}. */
	public String kilos(long gramos) {
		long absoluto = Math.abs(gramos);
		long resto = absoluto % 1000;
		String texto = (gramos < 0 ? "-" : "") + (absoluto / 1000);
		return resto == 0 ? texto
				: texto + "." + String.format(Locale.ROOT, "%03d", resto);
	}

	// ---------------------------------------------------- mensajes en pesos

	/**
	 * Reexpresa en pesos los mensajes del servicio que salen en centavos. Las
	 * claves de error no cambian: solo cambia el texto que se pinta.
	 */
	public Map<String, String> enPesos(Map<String, String> errores) {
		if (errores.isEmpty()) {
			return errores;
		}
		Map<String, String> traducidos = new LinkedHashMap<>();
		errores.forEach((clave, mensaje) -> traducidos.put(clave, aPesos(mensaje)));
		return traducidos;
	}

	private static String aPesos(String mensaje) {
		if (mensaje == null) {
			return null;
		}
		// La frase de la tabla vive una sola vez, en el dominio (L2).
		if (TramoService.TABLA_INCOMPLETA.equals(mensaje)) {
			return TABLA_EN_PESOS;
		}
		Matcher rango = RANGO_EN_CENTAVOS.matcher(mensaje);
		if (rango.matches()) {
			return rango.group(1) + " debe estar entre " + FORMATO.pesos(0) + " y "
					+ FORMATO.pesos(Long.parseLong(rango.group(2))) + ".";
		}
		return mensaje;
	}

}
