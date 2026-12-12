package com.lavacontrol.catalogo;

import java.util.List;

/**
 * Servicio del catálogo con sus variantes.
 *
 * <p>La <em>regla de venta</em> (ADR-046, spec §5.4) vive aquí: un servicio
 * aparece en la captura de la orden solo si está activo y, además, tiene al
 * menos una variante activa con precio positivo o es de tipo
 * {@code PRECIO_VARIABLE}. Cualquier otro caso es un <strong>borrador</strong>:
 * se ve en {@code /catalogo} pero no se puede vender. Es la defensa contra
 * vender a precio cero con un catálogo a medio configurar.</p>
 */
public record Servicio(
		long id,
		String codigo,
		String nombre,
		TipoCalculo tipo,
		long minimoGramos,
		long minimoCentavos,
		boolean requiereAutorizacion,
		boolean permitePromocion,
		boolean activo,
		int orden,
		List<VarianteServicio> variantes) {

	public Servicio {
		variantes = variantes == null ? List.of() : List.copyOf(variantes);
	}

	/**
	 * ¿Se le puede cobrar, sin mirar si está activo? Al menos una variante
	 * activa con precio positivo, o tipo {@code PRECIO_VARIABLE} (costura):
	 * esa variante se cobra lo que acuerde el administrador.
	 */
	public boolean cobrable() {
		if (tipo == TipoCalculo.PRECIO_VARIABLE) {
			return true;
		}
		return variantes.stream().anyMatch(VarianteServicio::vendible);
	}

	/** Regla de venta completa: activo y cobrable. */
	public boolean vendible() {
		return activo && cobrable();
	}

	/**
	 * Estado que muestra {@code /catalogo}: {@code Activo} si se puede vender,
	 * {@code Borrador} si está activo sin precio válido e {@code Inactivo} si
	 * está desactivado.
	 */
	public String estado() {
		if (!activo) {
			return "Inactivo";
		}
		return vendible() ? "Activo" : "Borrador";
	}

}
