package com.lavacontrol.shared;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RelojSistemaTest {

	private static final Instant INSTANTE_FIJO = Instant.parse("2026-01-01T12:00:00Z");

	@Test
	void ahora_conRelojFijo_devuelveElInstanteConfigurado() {
		Reloj reloj = new RelojSistema(Clock.fixed(INSTANTE_FIJO, ZoneOffset.UTC));

		assertThat(reloj.ahora()).isEqualTo(INSTANTE_FIJO);
	}

	@Test
	void ahora_porDefectoDevuelveUnInstante() {
		assertThat(new RelojSistema().ahora()).isNotNull();
	}

	@Test
	void constructor_rechazaRelojNulo() {
		assertThatThrownBy(() -> new RelojSistema(null))
			.isInstanceOf(NullPointerException.class);
	}

}
