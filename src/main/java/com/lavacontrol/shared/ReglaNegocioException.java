package com.lavacontrol.shared;

/**
 * Incumplimiento de una regla de negocio (mensaje en español).
 */
public class ReglaNegocioException extends RuntimeException {

	public ReglaNegocioException(String mensaje) {
		super(mensaje);
	}

	public ReglaNegocioException(String mensaje, Throwable causa) {
		super(mensaje, causa);
	}

}
