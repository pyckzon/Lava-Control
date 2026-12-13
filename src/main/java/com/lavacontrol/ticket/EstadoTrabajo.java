package com.lavacontrol.ticket;

/**
 * Estados del trabajo de impresión (spec §11.4): {@code PENDIENTE} espera la
 * cola, {@code EN_PROCESO} está reclamado, {@code IMPRESO} salió y
 * {@code FALLIDO} no salió —y por eso queda reimprimible—.
 */
public enum EstadoTrabajo {

	PENDIENTE, EN_PROCESO, IMPRESO, FALLIDO;

	/** ¿La copia en este estado admite reimpresión? (spec §11.4). */
	public boolean esImprimible() {
		return this == IMPRESO || this == FALLIDO;
	}

}
