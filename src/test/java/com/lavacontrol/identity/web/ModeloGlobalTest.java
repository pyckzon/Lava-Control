package com.lavacontrol.identity.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

import static org.assertj.core.api.Assertions.assertThat;

/** Iniciales del monograma de la marca (Fase 1.1): caso normal y límites. */
class ModeloGlobalTest {

	@ParameterizedTest
	@CsvSource({
			"Lavandería Sol,LS",
			"lavandería sol,LS",
			"  Lavandería   Sol  ,LS",
			"Lavandería,L",
			"La Casa del Sol,LC"
	})
	void lasInicialesSonLasDosPrimerasPalabrasEnMayusculas(String nombre, String esperado) {
		assertThat(ModeloGlobal.inicialesDe(nombre)).isEqualTo(esperado);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@org.junit.jupiter.params.provider.ValueSource(strings = { "   " })
	void sinNombreUsableElMonogramaNoQuedaVacio(String nombre) {
		assertThat(ModeloGlobal.inicialesDe(nombre)).isEqualTo("?");
	}

	@Test
	void unaSolaLetraTambienMarca() {
		assertThat(ModeloGlobal.inicialesDe("L")).isEqualTo("L");
	}

	@Test
	void unCaracterFueraDelBmpCuentaComoUnaInicial() {
		// U+10428 (4F) ocupa dos unidades UTF-16: el límite de 2 iniciales
		// se cuenta en code points, no en char (L4).
		String iniciales = ModeloGlobal.inicialesDe("𐐨abc Sol");
		assertThat(iniciales).isEqualTo("𐐀S");
		assertThat(iniciales.codePointCount(0, iniciales.length())).isEqualTo(2);
	}
}
