package com.lavacontrol.catalogo;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reglas del servicio que sostienen la pantalla de tramos (ADR-049): la tabla
 * que se captura siempre tiene las 12 filas, con los huecos vacíos, para que el
 * guardado pueda repararla. Y una variante no admite unidades de tramo no
 * positivas.
 */
class ServicioTest {

	@Test
	void tablaTramosDevuelveLasDoceFilasDeUnaTablaCompleta() {
		List<Tramo> tabla = servicio(tramosCompletos()).tablaTramos();

		assertThat(tabla).hasSize(Tramo.MAX_UNIDADES);
		assertThat(tabla).extracting(Tramo::desde)
			.containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
		assertThat(tabla).extracting(Tramo::desde)
			.isEqualTo(tabla.stream().map(Tramo::hasta).toList());
		assertThat(tabla).allSatisfy(t -> assertThat(t.activo()).isTrue());
	}

	@Test
	void tablaTramosRellenaLosHuecosConFilasVacias() {
		List<Tramo> conHueco = tramosCompletos().stream()
			.filter(t -> t.desde() != 5)
			.toList();

		List<Tramo> tabla = servicio(conHueco).tablaTramos();

		assertThat(tabla).hasSize(Tramo.MAX_UNIDADES);
		Tramo hueco = tabla.get(4);
		assertThat(hueco.desde()).isEqualTo(5);
		assertThat(hueco.hasta()).isEqualTo(5);
		assertThat(hueco.id()).isZero();
		assertThat(hueco.precioTotalCentavos()).isZero();
		assertThat(hueco.activo()).isFalse();
		// Las demás filas conservan su precio.
		assertThat(tabla.get(0).precioTotalCentavos()).isEqualTo(100);
	}

	@Test
	void tablaTramosIgnoraLoQueQuedaFueraDelRango() {
		List<Tramo> conSobrante = new ArrayList<>(tramosCompletos());
		conSobrante.add(new Tramo(99, 1, 13, 13, 9999, true, 13));

		List<Tramo> tabla = servicio(conSobrante).tablaTramos();

		assertThat(tabla).hasSize(Tramo.MAX_UNIDADES);
		assertThat(tabla).extracting(Tramo::desde).doesNotContain(13);
	}

	@Test
	void unaVarianteConUnidadesDeTramoNoPositivasSeRechaza() {
		assertThatThrownBy(() -> new VarianteServicio(1, 1, "Grande", 0, 1000L, true, false,
				true, 0))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("unidades");
		assertThatThrownBy(() -> new VarianteServicio(1, 1, "Grande", 0, 1000L, true, false,
				true, -2))
			.isInstanceOf(IllegalArgumentException.class);
	}

	// ---------------------------------------------------------------- apoyo

	private static Servicio servicio(List<Tramo> tramos) {
		return new Servicio(1, "PLANCHADO", "Planchado", TipoCalculo.POR_PIEZA, 0, 0,
				false, false, true, 15, List.of(), tramos);
	}

	private static List<Tramo> tramosCompletos() {
		List<Tramo> tabla = new ArrayList<>(Tramo.MAX_UNIDADES);
		for (int unidades = 1; unidades <= Tramo.MAX_UNIDADES; unidades++) {
			tabla.add(new Tramo(unidades, 1, unidades, unidades, unidades * 100L, true,
					unidades));
		}
		return tabla;
	}

}
