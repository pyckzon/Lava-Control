package com.lavacontrol.shared;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class ZonaNegocioTest {

	@Test
	void zona_esAmericaMexicoCity() {
		assertThat(ZonaNegocio.ZONA).isEqualTo(ZoneId.of("America/Mexico_City"));
	}

	@Test
	void zona_esUnaConstanteReutilizable() {
		assertThat(ZonaNegocio.ZONA).isSameAs(ZonaNegocio.ZONA);
	}

}
