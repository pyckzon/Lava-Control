package com.lavacontrol.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.ZoneId;

/**
 * Configuración del negocio (spec §15): nombre, datos de contacto y zona
 * horaria. Las fechas de negocio se interpretan siempre en esta zona.
 */
@ConfigurationProperties(prefix = "lava.business")
public record LavaBusinessProperties(
		String timezone,
		String nombre,
		String direccion,
		String telefono,
		String lema) {

	/** Zona horaria del negocio; nunca la del sistema. */
	public ZoneId zona() {
		return ZoneId.of(timezone);
	}

}
