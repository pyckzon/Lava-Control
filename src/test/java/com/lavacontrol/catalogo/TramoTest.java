package com.lavacontrol.catalogo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reglas del tramo como valor (ADR-049): un tramo solo aporta a la venta si
 * está activo con precio, y contiene unidades dentro de su rango, inclusive
 * los extremos.
 */
class TramoTest {

	@Test
	void vendibleSoloSiEstaActivoYPrecioMayorQueCero() {
		assertThat(tramo(1500, true).vendible()).isTrue();
		assertThat(tramo(1500, false).vendible()).isFalse();
		assertThat(tramo(0, true).vendible()).isFalse();
		assertThat(tramo(-1, true).vendible()).isFalse();
	}

	@Test
	void contieneLosExtremosDelRangoYRechazaFueraDeEl() {
		Tramo tramo = new Tramo(1, 1, 3, 5, 4500, true, 3);

		assertThat(tramo.contiene(3)).isTrue();
		assertThat(tramo.contiene(5)).isTrue();
		assertThat(tramo.contiene(4)).isTrue();
		assertThat(tramo.contiene(2)).isFalse();
		assertThat(tramo.contiene(6)).isFalse();
	}

	private static Tramo tramo(long precioTotalCentavos, boolean activo) {
		return new Tramo(1, 1, 1, 1, precioTotalCentavos, activo, 1);
	}

}
