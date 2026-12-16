package com.lavacontrol.order;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bordes del cargo por almacenamiento (ADR-062): completado el día 1, el
 * día 15 cuesta $0 y el día 16 cuesta $2.00; domingo no altera el conteo
 * de días naturales corridos.
 */
class CalculadoraAlmacenamientoTest {

	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");
	/** 2026-03-01 12:00 local (domingo). */
	private static final Instant COMPLETADO = Instant.parse("2026-03-01T18:00:00Z");

	@Test
	void dentroDelPlazoDeQuinceDiasNoHayCargo() {
		assertThat(cargo(LocalDate.of(2026, 3, 1))).isEqualTo(new CalculadoraAlmacenamiento.Cargo(0, 0));
		assertThat(cargo(LocalDate.of(2026, 3, 15))).isEqualTo(new CalculadoraAlmacenamiento.Cargo(0, 0));
	}

	@Test
	void desdeElDia16CuestaDosPesosPorDiaCorrido() {
		assertThat(cargo(LocalDate.of(2026, 3, 16)))
			.isEqualTo(new CalculadoraAlmacenamiento.Cargo(1, 200));
		assertThat(cargo(LocalDate.of(2026, 3, 20)))
			.isEqualTo(new CalculadoraAlmacenamiento.Cargo(5, 1000));
	}

	@Test
	void canceladoCanceladaOEntregadaNoGeneranCargo() {
		assertThat(CalculadoraAlmacenamiento.calcular(COMPLETADO, LocalDate.of(2026, 3, 20),
				ZONA, true, EstadoOrden.LISTA).centavos()).isZero();
		assertThat(CalculadoraAlmacenamiento.calcular(COMPLETADO, LocalDate.of(2026, 3, 20),
				ZONA, false, EstadoOrden.CANCELADA).centavos()).isZero();
		assertThat(CalculadoraAlmacenamiento.calcular(COMPLETADO, LocalDate.of(2026, 3, 20),
				ZONA, false, EstadoOrden.ENTREGADA).centavos()).isZero();
		assertThat(CalculadoraAlmacenamiento.calcular(null, LocalDate.of(2026, 3, 20), ZONA,
				false, EstadoOrden.LISTA).centavos()).isZero();
	}

	private static CalculadoraAlmacenamiento.Cargo cargo(LocalDate hoy) {
		return CalculadoraAlmacenamiento.calcular(COMPLETADO, hoy, ZONA, false,
				EstadoOrden.LISTA);
	}
}
