package com.lavacontrol.shared;

import java.time.ZoneId;

/**
 * Zona horaria del negocio; nunca se usa la zona del sistema.
 */
public final class ZonaNegocio {

	public static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private ZonaNegocio() {
	}

}
