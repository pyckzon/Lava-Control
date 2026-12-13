package com.lavacontrol.shared;

/**
 * Acceso denegado por rol (mensaje en español). Es la excepción de dominio
 * que lanzan los servicios cuando el rol del actor no está autorizado; la
 * capa web la mapeará a HTTP 403 (spec §12), sin que el dominio dependa de
 * Spring Security.
 */
public class AccesoDenegadoException extends RuntimeException {

	public AccesoDenegadoException(String mensaje) {
		super(mensaje);
	}

	public AccesoDenegadoException(String mensaje, Throwable causa) {
		super(mensaje, causa);
	}

}
