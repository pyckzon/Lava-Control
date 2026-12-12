package com.lavacontrol.clientes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regla congelada de normalización de nombres (ADR-048).
 *
 * <p>Esta tabla es el contrato del backfill: la migración {@code V6} recalcula
 * {@code nombre_normalizado} con esta misma función, así que si alguien cambia
 * la regla, estas filas deben cambiar de forma consciente. Si la tabla se
 * rompe sin querer, una instalación nueva dejaría de encontrar lo que ya tiene
 * en su base.</p>
 */
class NormalizadorNombreTest {

	@ParameterizedTest(name = "{0} → {1}")
	@CsvSource(delimiter = '|', value = {
			"María Fernanda       | maria fernanda",
			"MARÍA  FERNANDA      | maria fernanda",
			"  ñandú              | nandu",
			"Peña   Ruiz          | pena ruiz",
			"ANA                  | ana",
			"José Ángel Núñez     | jose angel nunez",
			"  Lavado   de ropa   | lavado de ropa",
			"123                  | 123",
			"ÁÉÍÓÚÜÑ              | aeiouun" })
	void normalizaAcentosMayusculasYEspacios(String entrada, String esperado) {
		assertThat(NormalizadorNombre.normalizar(entrada)).isEqualTo(esperado);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   ", "\t", "\n" })
	void unValorVacioONuloQuedaEnCadenaVacia(String entrada) {
		assertThat(NormalizadorNombre.normalizar(entrada)).isEmpty();
	}

	@Test
	void esIdempotente() {
		String unaVez = NormalizadorNombre.normalizar("  María   Fernanda ");
		assertThat(NormalizadorNombre.normalizar(unaVez)).isEqualTo(unaVez);
	}

	@Test
	void noCambiaLosDigitosNiLaPuntuacion() {
		assertThat(NormalizadorNombre.normalizar("Cliente #7 (mostrador)"))
			.isEqualTo("cliente #7 (mostrador)");
	}

}
