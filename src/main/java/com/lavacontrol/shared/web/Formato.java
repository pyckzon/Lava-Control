package com.lavacontrol.shared.web;

import java.math.BigDecimal;

/**
 * Formato de presentación para pantallas y tickets. El dominio guarda centavos
 * y gramos enteros; convertir a texto es responsabilidad de la vista, y vive
 * aquí para que todas las pantallas muestren el mismo formato.
 *
 * <p>No usa {@code NumberFormat} ni {@code String.format}: el resultado no
 * depende del idioma de la máquina, así que las pruebas son deterministas.</p>
 */
public final class Formato {

	/**
	 * Monto con separador de miles y dos decimales: {@code 123450 → $1,234.50}.
	 * Los negativos se muestran con el signo antes del símbolo.
	 */
	public String pesos(long centavos) {
		boolean negativo = centavos < 0;
		long absoluto = Math.abs(centavos);
		long enteros = absoluto / 100;
		long decimales = absoluto % 100;

		StringBuilder texto = new StringBuilder();
		if (negativo) {
			texto.append('-');
		}
		texto.append('$').append(agrupar(enteros)).append('.');
		if (decimales < 10) {
			texto.append('0');
		}
		return texto.append(decimales).toString();
	}

	/**
	 * Peso sin ceros sobrantes: {@code 5000 → 5 kg}, {@code 6200 → 6.2 kg},
	 * {@code 5001 → 5.001 kg}.
	 */
	public String kilogramos(long gramos) {
		return BigDecimal.valueOf(gramos, 3).stripTrailingZeros().toPlainString() + " kg";
	}

	private static String agrupar(long valor) {
		String digitos = Long.toString(valor);
		StringBuilder agrupado = new StringBuilder(digitos.length() + 4);
		for (int posicion = 0; posicion < digitos.length(); posicion++) {
			if (posicion > 0 && (digitos.length() - posicion) % 3 == 0) {
				agrupado.append(',');
			}
			agrupado.append(digitos.charAt(posicion));
		}
		return agrupado.toString();
	}

}
