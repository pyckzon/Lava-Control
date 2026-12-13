package com.lavacontrol.catalogo;

/**
 * Variante de un servicio (tamaño, pieza o modelo) con su precio en centavos.
 * Nunca se borra: se desactiva (ADR-046).
 *
 * <p>{@code unidadesTramo} es cuántas unidades de la tabla de tramos aporta
 * cada pieza de esta variante (ADR-049, spec §5.6): Normal = 1, Grande = 2. No
 * cambia el precio ni la comisión de la variante; solo cuenta para elegir el
 * tramo de la orden. La comisión se cobra por la variante tal como está
 * guardada, sin multiplicarla por estas unidades.</p>
 */
public record VarianteServicio(
		long id,
		long servicioId,
		String nombre,
		long precioCentavos,
		Long precioComisionCentavos,
		boolean esGrande,
		boolean esExtraGrande,
		boolean activo,
		int unidadesTramo) {

	/** Variante que aporta una unidad al tramo: el caso de todo menos Planchado. */
	public VarianteServicio(long id, long servicioId, String nombre, long precioCentavos,
			Long precioComisionCentavos, boolean esGrande, boolean esExtraGrande, boolean activo) {
		this(id, servicioId, nombre, precioCentavos, precioComisionCentavos, esGrande,
				esExtraGrande, activo, 1);
	}

	public VarianteServicio {
		if (unidadesTramo < 1) {
			throw new IllegalArgumentException(
					"Las unidades de tramo de una variante deben ser mayores que cero.");
		}
	}

	/** Una variante aporta a la regla de venta solo si está activa y con precio. */
	public boolean vendible() {
		return activo && precioCentavos > 0;
	}

}
