package com.lavacontrol.order;

/**
 * Línea que pide el llamador al capturar la orden: solo identificadores y
 * cantidades del catálogo. Los precios y totales los resuelve el servidor con
 * {@code CalculadoraOrden}; el navegador nunca los manda (spec §7).
 *
 * @param servicioId   id del servicio del catálogo
 * @param varianteId   id de la variante; {@code null} en {@code PRECIO_VARIABLE}
 * @param cantidad     piezas; 1 en {@code POR_KG} y en costura
 * @param pesoGramos   gramos; 0 en las líneas que no se cobran por kilo
 * @param cargas       cargas de lavado/secado, al menos 1
 * @param descripcion  texto de la línea que se imprime en el ticket (obligatorio)
 * @param observaciones nota interna de la línea (opcional)
 * @param montoCentavos monto capturado en {@code PRECIO_VARIABLE}; 0 en los demás
 */
public record LineaSolicitada(
		long servicioId,
		Long varianteId,
		int cantidad,
		long pesoGramos,
		int cargas,
		String descripcion,
		String observaciones,
		long montoCentavos) {

	/** Línea normal: sin observaciones ni monto de costura. */
	public LineaSolicitada(long servicioId, Long varianteId, int cantidad, long pesoGramos,
			int cargas, String descripcion) {
		this(servicioId, varianteId, cantidad, pesoGramos, cargas, descripcion, null, 0);
	}

}
