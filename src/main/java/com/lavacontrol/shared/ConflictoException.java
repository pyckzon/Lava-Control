package com.lavacontrol.shared;

/**
 * Conflicto de concurrencia o de unicidad (mensaje en español).
 */
public class ConflictoException extends RuntimeException {

	public ConflictoException(String mensaje) {
		super(mensaje);
	}

	public ConflictoException(String mensaje, Throwable causa) {
		super(mensaje, causa);
	}

}
