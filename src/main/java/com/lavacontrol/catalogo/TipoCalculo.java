package com.lavacontrol.catalogo;

/**
 * Tipos de cálculo del catálogo. Coinciden con el {@code CHECK} de la tabla
 * {@code servicio}, pero solo cinco están implementados en Fase 1 (ADR-046):
 * los otros dos existen en el esquema y se muestran como <em>no disponibles</em>
 * con el motivo; no se pueden crear ni activar desde la interfaz.
 */
public enum TipoCalculo {

	POR_KG("Por kg", true, null),
	POR_TAMANO("Por tamaño", true, null),
	POR_PIEZA("Por pieza", true, null),
	POR_PIEZA_GRANDE("Por pieza grande", true, null),
	PRECIO_VARIABLE("Precio variable", true, null),
	POR_ARTICULO("Por artículo", false,
			"\"Por artículo\" no está implementada en esta versión: cree cada artículo "
					+ "de tintorería como \"Por pieza\"."),
	DOMICILIO_KM("Por domicilio (km)", false,
			"El domicilio no es una línea de la orden: se captura con el panel "
					+ "de kilos de la nota y se cobra una vez por orden (ADR-055).");

	private final String etiqueta;
	private final boolean disponible;
	private final String motivo;

	TipoCalculo(String etiqueta, boolean disponible, String motivo) {
		this.etiqueta = etiqueta;
		this.disponible = disponible;
		this.motivo = motivo;
	}

	/** Nombre para mostrar en pantallas y tickets. */
	public String etiqueta() {
		return etiqueta;
	}

	/** Solo los tipos implementados se pueden crear ni activar (spec §5.4). */
	public boolean disponible() {
		return disponible;
	}

	/** Motivo por el que no está disponible; {@code null} si lo está. */
	public String motivoNoDisponible() {
		return motivo;
	}

}
