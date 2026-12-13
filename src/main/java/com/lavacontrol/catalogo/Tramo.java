package com.lavacontrol.catalogo;

/**
 * Tramo de precio por cantidad de un servicio (ADR-049, spec §5.6): el precio
 * total de una orden según sus unidades, de 1 a 12. La tabla puede ser no
 * monótona (10 = 12000, 11 = 13500, 12 = 12000): eso es intencional. Nunca se
 * borra: se desactiva (ADR-046).
 */
public record Tramo(
		long id,
		long servicioId,
		int desde,
		int hasta,
		long precioTotalCentavos,
		boolean activo,
		int orden) {

	/** La tabla de Fase 1 cubre de 1 a 12 unidades (spec §5.6). */
	public static final int MAX_UNIDADES = 12;

	/** Un tramo aporta a la regla de venta solo si está activo y con precio. */
	public boolean vendible() {
		return activo && precioTotalCentavos > 0;
	}

	/** ¿Contiene la cantidad de unidades indicada? */
	public boolean contiene(int unidades) {
		return desde <= unidades && unidades <= hasta;
	}

}
