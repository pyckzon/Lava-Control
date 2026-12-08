package com.lavacontrol.shared;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PesoTest {

	@Test
	void deKilogramos_conSeisPuntosDosKgDa6200Gramos() {
		assertThat(Peso.deKilogramos(new BigDecimal("6.2"))).isEqualTo(new Peso(6200));
	}

	@Test
	void deKilogramos_conCincoKgDa5000Gramos() {
		assertThat(Peso.deKilogramos(new BigDecimal("5"))).isEqualTo(new Peso(5000));
	}

	@Test
	void deKilogramos_conUnGramoDa1Gramo() {
		assertThat(Peso.deKilogramos(new BigDecimal("0.001"))).isEqualTo(new Peso(1));
	}

	@Test
	void deKilogramos_conTresEnterosDa3000Gramos() {
		assertThat(Peso.deKilogramos(new BigDecimal("3.0"))).isEqualTo(new Peso(3000));
	}

	@Test
	void deKilogramos_conCeroDaPesoCero() {
		Peso peso = Peso.deKilogramos(BigDecimal.ZERO);

		assertThat(peso).isEqualTo(Peso.CERO);
		assertThat(peso.esCero()).isTrue();
	}

	@Test
	void constructor_rechazaGramosNegativos() {
		assertThatThrownBy(() -> new Peso(-1))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("negativo");
	}

	@Test
	void deKilogramos_rechazaValoresNegativos() {
		assertThatThrownBy(() -> Peso.deKilogramos(new BigDecimal("-0.5")))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("negativo");
	}

	@Test
	void deKilogramos_rechazaMasDeTresDecimales() {
		assertThatThrownBy(() -> Peso.deKilogramos(new BigDecimal("0.0005")))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("3 decimales");
	}

	@Test
	void deKilogramos_aceptaCerosFinalesSinContarDecimales() {
		assertThat(Peso.deKilogramos(new BigDecimal("6.2000"))).isEqualTo(new Peso(6200));
	}

	@Test
	void deKilogramos_rechazaValorFueraDeRangoConMensajePropio() {
		assertThatThrownBy(() -> Peso.deKilogramos(new BigDecimal("1E+30")))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("fuera de rango");
	}

	@Test
	void deKilogramos_rechazaValorNulo() {
		assertThatThrownBy(() -> Peso.deKilogramos(null))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void max_devuelveElPesoMayor() {
		assertThat(new Peso(6200).max(new Peso(5000))).isEqualTo(new Peso(6200));
		assertThat(new Peso(5000).max(new Peso(6200))).isEqualTo(new Peso(6200));
	}

	@Test
	void max_conPesosIgualesDevuelveElMismoValor() {
		assertThat(new Peso(5000).max(new Peso(5000))).isEqualTo(new Peso(5000));
	}

	@Test
	void aKilogramos_devuelveExactamenteTresDecimales() {
		assertThat(new Peso(6200).aKilogramos()).isEqualTo(new BigDecimal("6.200"));
		assertThat(new Peso(5000).aKilogramos()).isEqualTo(new BigDecimal("5.000"));
		assertThat(Peso.CERO.aKilogramos()).isEqualTo(new BigDecimal("0.000"));
		assertThat(new Peso(1).aKilogramos()).isEqualTo(new BigDecimal("0.001"));
	}

	@Test
	void esCero_distigueCeroDeOtrosPesos() {
		assertThat(Peso.CERO.esCero()).isTrue();
		assertThat(new Peso(1).esCero()).isFalse();
	}

}
