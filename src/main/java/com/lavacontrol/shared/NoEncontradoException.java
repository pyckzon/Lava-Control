package com.lavacontrol.shared;

/**
 * Recurso de negocio inexistente (mensaje en español).
 */
public class NoEncontradoException extends RuntimeException {

	public NoEncontradoException(String mensaje) {
		super(mensaje);
	}

	public NoEncontradoException(String mensaje, Throwable causa) {
		super(mensaje, causa);
	}

}
