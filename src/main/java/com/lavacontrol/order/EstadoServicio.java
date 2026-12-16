package com.lavacontrol.order;

import java.util.Optional;

/**
 * Estado por servicio de una línea (ADR-062): recorrido estrictamente
 * secuencial {@code RECIBIDO → EN_PROCESO → COMPLETADO → ENTREGADO} por
 * escaneo del código de barras del folio.
 */
public enum EstadoServicio {

	RECIBIDO, EN_PROCESO, COMPLETADO, ENTREGADO;

	/** Nombre para mostrar en pantallas, en español. */
	public String etiqueta() {
		return switch (this) {
			case RECIBIDO -> "Recibido";
			case EN_PROCESO -> "En proceso";
			case COMPLETADO -> "Completado";
			case ENTREGADO -> "Entregado";
		};
	}

	/** Etiqueta del siguiente estado para el botón «Avanzar a …» (vacía si entregado). */
	public String siguienteEtiqueta() {
		return siguiente().map(EstadoServicio::etiqueta).orElse("");
	}

	/** El estado siguiente en la secuencia; vacío si ya está entregado. */
	public Optional<EstadoServicio> siguiente() {
		return switch (this) {
			case RECIBIDO -> Optional.of(EN_PROCESO);
			case EN_PROCESO -> Optional.of(COMPLETADO);
			case COMPLETADO -> Optional.of(ENTREGADO);
			case ENTREGADO -> Optional.empty();
		};
	}
}
