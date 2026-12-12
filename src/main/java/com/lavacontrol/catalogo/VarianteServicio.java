package com.lavacontrol.catalogo;

/**
 * Variante de un servicio (tamaño, pieza o modelo) con su precio en centavos.
 * Nunca se borra: se desactiva (ADR-046).
 */
public record VarianteServicio(
		long id,
		long servicioId,
		String nombre,
		long precioCentavos,
		Long precioComisionCentavos,
		boolean esGrande,
		boolean esExtraGrande,
		boolean activo) {

	/** Una variante aporta a la regla de venta solo si está activa y con precio. */
	public boolean vendible() {
		return activo && precioCentavos > 0;
	}

}
