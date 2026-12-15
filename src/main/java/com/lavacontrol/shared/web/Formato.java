package com.lavacontrol.shared.web;

import java.math.BigDecimal;
import java.util.Locale;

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

	/**
	 * Peso tal como se teclea en un campo: {@code 6200 → 6.2},
	 * {@code 5000 → 5}, {@code 4750 → 4.750}. Sin unidad; los decimales van
	 * completos para que el texto vuelva a entrar igual que salió.
	 */
	public String kilos(long gramos) {
		long absoluto = Math.abs(gramos);
		long resto = absoluto % 1000;
		String texto = (gramos < 0 ? "-" : "") + (absoluto / 1000);
		return resto == 0 ? texto : texto + "." + String.format(Locale.ROOT, "%03d", resto);
	}

	/**
	 * Monto con separador de miles y dos decimales, sin símbolo:
	 * {@code 1500 → 15.00}, {@code 100000 → 1000.00}. Es lo que se teclea en
	 * un campo de dinero; {@link #pesos(long)} agrega el símbolo para mostrar.
	 */
	public String monto(long centavos) {
		boolean negativo = centavos < 0;
		long absoluto = Math.abs(centavos);
		long decimales = absoluto % 100;
		return (negativo ? "-" : "") + (absoluto / 100) + "." + (decimales < 10 ? "0" : "")
				+ decimales;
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
