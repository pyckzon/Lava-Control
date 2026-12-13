package com.lavacontrol.shared.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Gramática común de captura (revisión L3): la misma lectura de lo que se
 * teclea en el catálogo y en la nota. Cada caso se prueba en su normal, en su
 * límite y en su inválido; el texto de error lo pone cada pantalla.
 */
class CapturaTest {

	// ------------------------------------------------------------ montos

	@Test
	void montosEnPesosSeConviertenACentavos() {
		assertThat(Captura.aCentavos("20"))
			.extracting(Captura.Resultado::valor, Captura.Resultado::fallo)
			.containsExactly(2000L, Captura.Fallo.NINGUNO);
		assertThat(Captura.aCentavos("20.00").valor()).isEqualTo(2000L);
		assertThat(Captura.aCentavos("$20.00").valor()).isEqualTo(2000L);
		assertThat(Captura.aCentavos(" 1,234.56 ").valor()).isEqualTo(123456L);
	}

	@Test
	void limitesDelMonto() {
		assertThat(Captura.aCentavos("0")).extracting(Captura.Resultado::valor,
			Captura.Resultado::fallo).containsExactly(0L, Captura.Fallo.NINGUNO);
		assertThat(Captura.aCentavos("0.01").valor()).isEqualTo(1L);
		assertThat(Captura.aCentavos("1,000.00").valor()).isEqualTo(100000L);
	}

	@Test
	void montoNegativoSeClasificaSinOcultarElValor() {
		Captura.Resultado capturado = Captura.aCentavos("-5.50");

		assertThat(capturado.fallo()).isEqualTo(Captura.Fallo.NEGATIVO);
		assertThat(capturado.valor()).isEqualTo(-550L);
	}

	@Test
	void montoSinDatoSeClasaComoTal() {
		assertThat(Captura.aCentavos(null).fallo()).isEqualTo(Captura.Fallo.SIN_DATO);
		assertThat(Captura.aCentavos("").fallo()).isEqualTo(Captura.Fallo.SIN_DATO);
		assertThat(Captura.aCentavos("   ").fallo()).isEqualTo(Captura.Fallo.SIN_DATO);
		assertThat(Captura.aCentavos(null).sinDato()).isTrue();
	}

	@Test
	void montoSinNumeroSeClasaComoNoNumerico() {
		for (String texto : new String[] {"abc", "20,00", "1e2", "$", ".5", "20."}) {
			assertThat(Captura.aCentavos(texto).fallo())
				.as(texto)
				.isEqualTo(Captura.Fallo.NO_NUMERICO);
		}
	}

	@Test
	void montoConSimboloDePesosYNegativoSeLeeIgual() {
		// El símbolo se admite antes del número; el signo negativo se conserva
		// para que el dominio sea quien lo rechace.
		assertThat(Captura.aCentavos("$-5").fallo()).isEqualTo(Captura.Fallo.NEGATIVO);
		assertThat(Captura.aCentavos("$-5").valor()).isEqualTo(-500L);
	}

	@Test
	void montoConMasDeDosDecimalesSeClasaComoDecimales() {
		assertThat(Captura.aCentavos("20.005").fallo()).isEqualTo(Captura.Fallo.DECIMALES);
		assertThat(Captura.aCentavos("-20.005").fallo()).isEqualTo(Captura.Fallo.DECIMALES);
		// Límite: dos decimales sí pasan.
		assertThat(Captura.aCentavos("20.99").fallo()).isEqualTo(Captura.Fallo.NINGUNO);
	}

	@Test
	void montoQueNoCabeEnElEnteroSeClasaComoRango() {
		assertThat(Captura.aCentavos("9,999,999,999,999,999,999").fallo())
			.isEqualTo(Captura.Fallo.RANGO);
		assertThat(Captura.aCentavos("9,999,999,999,999,999,999").valor()).isZero();
	}

	@Test
	void elResultadoSeClasificaComoValidoSoloSiNoHuboFallas() {
		assertThat(Captura.aCentavos("20.00").valido()).isTrue();
		assertThat(Captura.aCentavos("20.005").valido()).isFalse();
		assertThat(Captura.aCentavos("").valido()).isFalse();
	}

	// -------------------------------------------------------------- kilos

	@Test
	void kilosSeConviertenAGramosDelegandoEnElDominio() {
		assertThat(Captura.aGramos("5"))
			.extracting(Captura.Resultado::valor, Captura.Resultado::fallo)
			.containsExactly(5000L, Captura.Fallo.NINGUNO);
		assertThat(Captura.aGramos("4.750").valor()).isEqualTo(4750L);
		assertThat(Captura.aGramos("0").valor()).isEqualTo(0L);
		assertThat(Captura.aGramos("0.001").valor()).isEqualTo(1L);
	}

	@Test
	void kiloNegativoSeClasificaSinOcultarElValor() {
		Captura.Resultado capturado = Captura.aGramos("-4.750");

		assertThat(capturado.fallo()).isEqualTo(Captura.Fallo.NEGATIVO);
		assertThat(capturado.valor()).isEqualTo(-4750L);
	}

	@Test
	void kilosSinDatoYSinNumeroSeClasanAparte() {
		assertThat(Captura.aGramos(null).fallo()).isEqualTo(Captura.Fallo.SIN_DATO);
		assertThat(Captura.aGramos("cinco").fallo()).isEqualTo(Captura.Fallo.NO_NUMERICO);
	}

	@Test
	void kilosConMasDeTresDecimalesSeClasanComoDecimales() {
		assertThat(Captura.aGramos("4.7505").fallo()).isEqualTo(Captura.Fallo.DECIMALES);
		// Límite: tres decimales exactos sí pasan.
		assertThat(Captura.aGramos("4.750").fallo()).isEqualTo(Captura.Fallo.NINGUNO);
	}

	@Test
	void kiloQueNoCabeEnElEnteroSeClasaComoRango() {
		assertThat(Captura.aGramos("999999999999999999999").fallo())
			.isEqualTo(Captura.Fallo.RANGO);
	}

}
