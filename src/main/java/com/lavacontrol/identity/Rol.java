package com.lavacontrol.identity;

/**
 * Roles del sistema; coinciden con el CHECK de la tabla {@code usuario}.
 */
public enum Rol {

	OPERADOR,
	ADMINISTRADOR,
	SOPORTE;

	/** Autoridad que consume Spring Security ({@code ROLE_<rol>}). */
	public String autoridad() {
		return "ROLE_" + name();
	}

}
