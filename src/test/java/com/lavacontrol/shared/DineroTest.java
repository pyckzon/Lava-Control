package com.lavacontrol.shared;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DineroTest {

	@Test
	void mas_sumaDosMontosPositivos() {
		assertThat(new Dinero(10000).mas(new Dinero(2500))).isEqualTo(new Dinero(12500));
	}

	@Test
	void mas_aceptaMontosNegativosParaReversos() {
		assertThat(new Dinero(10000).mas(new Dinero(-3000))).isEqualTo(new Dinero(7000));
	}

	@Test
	void mas_conMontoNuloEsRechazado() {
		assertThatThrownBy(() -> new Dinero(100).mas(null))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void mas_desbordaElRangoDeLong() {
		assertThatThrownBy(() -> new Dinero(Long.MAX_VALUE).mas(new Dinero(1)))
			.isInstanceOf(ArithmeticException.class);
	}

	@Test
	void menos_restaDosMontos() {
		assertThat(new Dinero(10000).menos(new Dinero(3000))).isEqualTo(new Dinero(7000));
	}

	@Test
	void menos_puedeDejarUnMontoNegativo() {
		Dinero resultado = new Dinero(1000).menos(new Dinero(3000));

		assertThat(resultado).isEqualTo(new Dinero(-2000));
		assertThat(resultado.esNegativo()).isTrue();
	}

	@Test
	void multiplicar_multiplicaPorTres() {
		assertThat(new Dinero(2000).multiplicar(3)).isEqualTo(new Dinero(6000));
	}

	@Test
	void multiplicar_porCeroYNegativo() {
		assertThat(new Dinero(2000).multiplicar(0)).isEqualTo(Dinero.CERO);
		assertThat(new Dinero(2000).multiplicar(-2)).isEqualTo(new Dinero(-4000));
	}

	@Test
	void compararCon_ordenaMontosIncluyendoNegativos() {
		assertThat(new Dinero(-300).compararCon(new Dinero(500))).isNegative();
		assertThat(new Dinero(500).compararCon(new Dinero(-300))).isPositive();
		assertThat(new Dinero(450).compararCon(new Dinero(450))).isZero();
	}

	@Test
	void estados_esCeroYEsNegativo() {
		assertThat(Dinero.CERO.esCero()).isTrue();
		assertThat(Dinero.CERO.esNegativo()).isFalse();
		assertThat(new Dinero(1).esCero()).isFalse();
		assertThat(new Dinero(-1).esNegativo()).isTrue();
	}

	@Test
	void sumar_acumulaUnaColeccionDeMontos() {
		Dinero total = Dinero.sumar(List.of(
				new Dinero(10000), new Dinero(2500), new Dinero(-500)));

		assertThat(total).isEqualTo(new Dinero(12000));
	}

	@Test
	void sumar_conColeccionVaciaDevuelveCero() {
		assertThat(Dinero.sumar(List.of())).isEqualTo(Dinero.CERO);
	}

	@Test
	void sumar_conColeccionNulaOEelementoNuloEsRechazado() {
		assertThatThrownBy(() -> Dinero.sumar(null))
			.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> Dinero.sumar(List.of(new Dinero(1), null)))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void redondearMitadArriba_redondeaMediosHaciaArriba() {
		assertThat(Dinero.redondearMitadArriba(1, 2)).isEqualTo(1);   // 0.5
		assertThat(Dinero.redondearMitadArriba(3, 2)).isEqualTo(2);   // 1.5
		assertThat(Dinero.redondearMitadArriba(5, 2)).isEqualTo(3);   // 2.5
		assertThat(Dinero.redondearMitadArriba(7, 2)).isEqualTo(4);   // 3.5
	}

	@Test
	void redondearMitadArriba_redondeaAlEnteroMasCercano() {
		assertThat(Dinero.redondearMitadArriba(1, 3)).isEqualTo(0);   // 0.333
		assertThat(Dinero.redondearMitadArriba(2, 3)).isEqualTo(1);   // 0.667
		assertThat(Dinero.redondearMitadArriba(4, 4)).isEqualTo(1);
	}

	@Test
	void redondearMitadArriba_conCeroYNumeradorExacto() {
		assertThat(Dinero.redondearMitadArriba(0, 1000)).isZero();
		assertThat(Dinero.redondearMitadArriba(12000, 1000)).isEqualTo(12);
	}

	@Test
	void redondearMitadArriba_calculaElIvaDeEjemplo() {
		// roundHalfUp(1655.17) = 1655 y roundHalfUp(12000*16, 116) = 1655
		assertThat(Dinero.redondearMitadArriba(165517, 100)).isEqualTo(1655);
		assertThat(Dinero.redondearMitadArriba(12000 * 16, 116)).isEqualTo(1655);
	}

	@Test
	void redondearMitadArriba_rechazaNumeradorNegativo() {
		assertThatThrownBy(() -> Dinero.redondearMitadArriba(-1, 1000))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("numerador");
	}

	@Test
	void redondearMitadArriba_rechazaDenominadorCeroONegativo() {
		assertThatThrownBy(() -> Dinero.redondearMitadArriba(1, 0))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("denominador");
		assertThatThrownBy(() -> Dinero.redondearMitadArriba(1, -5))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("denominador");
	}

	@Test
	void redondearMitadArriba_propagaDesbordamientoDeLong() {
		assertThatThrownBy(() -> Dinero.redondearMitadArriba(Long.MAX_VALUE, 1))
			.isInstanceOf(ArithmeticException.class);
	}

}
