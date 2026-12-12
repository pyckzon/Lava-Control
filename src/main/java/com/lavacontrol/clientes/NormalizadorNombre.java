package com.lavacontrol.clientes;

import java.text.Normalizer;
import java.util.Locale;

/**
 * La única regla de normalización de nombres (ADR-048): sin acentos, en
 * minúsculas y con los espacios repetidos colapsados a uno.
 *
 * <p>Es lo que se guarda en {@code nombre_normalizado} desde {@code V5} y lo
 * que la migración {@code V6} recalcula sobre las filas existentes. Vive en su
 * propia clase, sin estado y de solo lectura, para que {@link ClienteService}
 * (el alta y la búsqueda) y {@link ReparadorNombreNormalizado} (el backfill)
 * no puedan divergir: si la regla cambiara en un solo lado, una instalación
 * nueva dejaría de encontrar lo que ya está en su base.</p>
 *
 * <p>Solo se usa desde métodos estáticos; el constructor es privado.</p>
 */
public final class NormalizadorNombre {

	private NormalizadorNombre() {
	}

	/**
	 * El nombre comparable.
	 *
	 * @param valor el nombre tal como lo tecleó el mostrador; puede ser nulo
	 * @return el valor comparable; nunca {@code null} (un nulo se trata como
	 *         cadena vacía)
	 */
	public static String normalizar(String valor) {
		String base = valor == null ? "" : valor.trim();
		String sinAcentos = Normalizer.normalize(base, Normalizer.Form.NFD)
			.replaceAll("\\p{M}+", "");
		return sinAcentos.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
	}

}
