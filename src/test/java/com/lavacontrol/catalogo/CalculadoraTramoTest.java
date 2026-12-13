package com.lavacontrol.catalogo;

import com.lavacontrol.shared.ReglaNegocioException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cálculo del planchado por tramos (ADR-049, spec §7.1): el subtotal sale de
 * la tabla de 1 a 12 unidades; a partir de 13, cada docena completa cuesta el
 * tramo 12 más el resto con la misma tabla. El prorrateo usa redondeo mitad
 * hacia arriba y la última línea absorbe la diferencia para que la suma sea
 * exacta. Cada regla se prueba en su caso normal, en su límite y en su caso
 * inválido.
 */
class CalculadoraTramoTest {

	/** La tabla de la spec §5.6, sin monotonía a propósito. */
	private static final long[] PRECIOS = {
			1500, 3000, 4500, 6000, 7500, 7000,
			8500, 10000, 11500, 12000, 13500, 12000};

	// ------------------------------------------------------------ subtotal

	@ParameterizedTest
	@CsvSource({
			"1, 1500",
			"5, 7500",
			"6, 7000",
			"10, 12000",
			"11, 13500",
			"12, 12000"
	})
	void subtotalDeUnaAOnceUnidadesUsaElTramoQueLasContiene(int unidades, long esperado) {
		assertThat(CalculadoraTramo.subtotal(unidades, tabla())).isEqualTo(esperado);
	}

	@Test
	void subtotalEnLosLimitesDeLaTablaUsaElTramoExacto() {
		// Límite inferior del par de prueba (6) y límite superior (12): la
		// docena no se multiplica todavía.
		assertThat(CalculadoraTramo.subtotal(6, tabla())).isEqualTo(7000);
		assertThat(CalculadoraTramo.subtotal(12, tabla())).isEqualTo(12000);
		// Un solo tramo con precio: 1 unidad cabe en él.
		assertThat(CalculadoraTramo.subtotal(1, tabla().subList(0, 1))).isEqualTo(1500);
	}

	@ParameterizedTest
	@CsvSource({
			"13, 13500",
			"24, 24000",
			"25, 25500"
	})
	void subtotalMasDeUnaDocenaMultiplicaElTramoDoceYSumaElResto(int unidades, long esperado) {
		assertThat(CalculadoraTramo.subtotal(unidades, tabla())).isEqualTo(esperado);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1, -12})
	void subtotalConUnidadesNoPositivasSeRechaza(int unidades) {
		assertThatThrownBy(() -> CalculadoraTramo.subtotal(unidades, tabla()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("unidades");
	}

	@Test
	void subtotalSinTramoQueCubraLasUnidadesSeRechaza() {
		List<Tramo> sinElDoce = tabla().subList(0, 11);
		List<Tramo> sinElUno = tabla().subList(1, 12);

		// 13 exige la docena: sin tramo 12 no hay precio.
		assertThatThrownBy(() -> CalculadoraTramo.subtotal(13, sinElDoce))
			.isInstanceOf(ReglaNegocioException.class);
		// El resto de 13 es 1: sin tramo 1 tampoco hay precio.
		assertThatThrownBy(() -> CalculadoraTramo.subtotal(13, sinElUno))
			.isInstanceOf(ReglaNegocioException.class);
		// Y en el rango directo, una unidad sin tramo que la contenga.
		assertThatThrownBy(() -> CalculadoraTramo.subtotal(1, sinElUno))
			.isInstanceOf(ReglaNegocioException.class);
		// Una tabla vacía no calcula nada.
		assertThatThrownBy(() -> CalculadoraTramo.subtotal(5, List.of()))
			.isInstanceOf(ReglaNegocioException.class);
	}

	@Test
	void subtotalConUnaListaNulaSeRechaza() {
		assertThatThrownBy(() -> CalculadoraTramo.subtotal(5, null))
			.isInstanceOf(NullPointerException.class);
	}

	// ------------------------------------------------------------ prorrateo

	@Test
	void prorratearOnceUnidadesSumaElSubtotalYLaUltimaLineaAbsorbeLaDiferencia() {
		// 9 piezas normales (1 unidad c/u) + 1 grande (2 unidades) = 11
		// unidades, cuyo subtotal es el tramo 11: 13500.
		List<Integer> lineas = List.of(1, 1, 1, 1, 1, 1, 1, 1, 1, 2);
		long subtotal = CalculadoraTramo.subtotal(11, tabla());

		List<Long> repartido = CalculadoraTramo.prorratear(subtotal, lineas);

		assertThat(subtotal).isEqualTo(13500);
		assertThat(repartido).hasSize(10);
		assertThat(repartido.stream().mapToLong(Long::longValue).sum())
			.isEqualTo(13500);
		// Cada normal: 13500 × 1/11 = 1227.27… → 1227 (mitad hacia arriba
		// solo aplica en .5 exacto, aquí redondea hacia abajo por el cociente).
		assertThat(repartido.subList(0, 9)).containsOnly(1227L);
		// La grande absorbe la diferencia: 13500 − 9 × 1227 = 2457, dos
		// centavos más de los que le tocarían (2455), para que la suma cierre.
		assertThat(repartido.get(9)).isEqualTo(2457L);
	}

	@Test
	void prorratearRedondeaMitadHaciaArribaYLaUltimaAbsorbe() {
		// 101 entre dos líneas iguales: 50.5 → 51 y la última 50.
		assertThat(CalculadoraTramo.prorratear(101, List.of(1, 1)))
			.containsExactly(51L, 50L);
		// Reparto exacto: sin redondeo ni absorción.
		assertThat(CalculadoraTramo.prorratear(100, List.of(1, 1)))
			.containsExactly(50L, 50L);
		// Tres líneas: 33.33 → 33, 33 y la última 34.
		assertThat(CalculadoraTramo.prorratear(100, List.of(1, 1, 1)))
			.containsExactly(33L, 33L, 34L);
	}

	@Test
	void prorratearLaSumaEsExactaParaCualquierReparto() {
		for (long subtotal = 1; subtotal <= 60; subtotal++) {
			List<Long> repartido = CalculadoraTramo.prorratear(subtotal, List.of(2, 3, 5));

			assertThat(repartido.stream().mapToLong(Long::longValue).sum())
				.as("subtotal %d", subtotal)
				.isEqualTo(subtotal);
		}
	}

	@Test
	void prorratearConSubtotalNoPositivoSeRechaza() {
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(0, List.of(1)))
			.isInstanceOf(ReglaNegocioException.class);
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(-100, List.of(1)))
			.isInstanceOf(ReglaNegocioException.class);
	}

	@Test
	void prorratearConUnSubtotalQueNoAlcanzaParaLasLineasSeRechaza() {
		// Cinco líneas de una unidad con un subtotal de 3 centavos: cada parte
		// redondeada (0.6 → 1) agota el subtotal antes de la última línea y la
		// dejaría en negativo. Es una llamada incoherente: se rechaza.
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(3, List.of(1, 1, 1, 1, 1)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("subtotal");
	}

	@Test
	void prorratearSinLineasOConLineaInvalidaSeRechaza() {
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(1500, List.of()))
			.isInstanceOf(ReglaNegocioException.class);
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(1500, List.of(0)))
			.isInstanceOf(ReglaNegocioException.class);
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(1500, List.of(-1)))
			.isInstanceOf(ReglaNegocioException.class);
		List<Integer> conNulo = Arrays.asList(1, null);
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(1500, conNulo))
			.isInstanceOf(ReglaNegocioException.class);
		assertThatThrownBy(() -> CalculadoraTramo.prorratear(1500, null))
			.isInstanceOf(NullPointerException.class);
	}

	// ---------------------------------------------------------------- apoyo

	private static List<Tramo> tabla() {
		List<Tramo> tramos = new ArrayList<>(PRECIOS.length);
		for (int i = 0; i < PRECIOS.length; i++) {
			tramos.add(new Tramo(i + 1, 1, i + 1, i + 1, PRECIOS[i], true, i + 1));
		}
		return tramos;
	}

}
