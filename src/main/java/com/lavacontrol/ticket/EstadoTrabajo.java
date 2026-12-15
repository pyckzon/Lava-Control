package com.lavacontrol.ticket;

/**
 * Estados del trabajo de impresión (spec §11.4): {@code PENDIENTE} espera la
 * cola, {@code EN_PROCESO} está reclamado, {@code IMPRESO} salió y
 * {@code FALLIDO} no salió —y por eso queda reimprimible—.
 */
public enum EstadoTrabajo {

	PENDIENTE, EN_PROCESO, IMPRESO, FALLIDO;

	/** Nombre para mostrar en pantallas, en español (Fase 1.1). */
	public String etiqueta() {
		return switch (this) {
			case PENDIENTE -> "Pendiente";
			case EN_PROCESO -> "En proceso";
			case IMPRESO -> "Impreso";
			case FALLIDO -> "Fallido";
		};
	}

	/** ¿La copia en este estado admite reimpresión? (spec §11.4). */
	public boolean esImprimible() {
		return this == IMPRESO || this == FALLIDO;
	}

}
