package com.lavacontrol.order;

import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.Tramo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.shared.Peso;
import com.lavacontrol.shared.ReglaNegocioException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cálculo puro de la orden (spec §7): mínimo de 5 kg, secado con mínimo por
 * monto y redondeo mitad hacia arriba, tamaños y piezas, planchado por tramos
 * con prorrateo y comisión lineal, precio variable, IVA informativo de la
 * orden y todas las validaciones de §7.1.1. Los precios y la tabla de tramos
 * son los de la spec §5.2 y §5.6; los datos son sintéticos. Cada regla se
 * prueba en su caso normal, en su límite y en su caso inválido.
 */
class CalculadoraOrdenTest {

	/** La tabla de tramos de la spec §5.6, sin monotonía a propósito. */
	private static final long[] PRECIOS_TRAMOS = { 1500, 3000, 4500, 6000, 7500, 7000,
			8500, 10000, 11500, 12000, 13500, 12000 };

	// ----------------------------------------------------- espec §7.2

	@Test
	void lavadoConTresKilosAplicaElMinimoDeCincoKilos() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 3000)));

		assertThat(orden.lineas()).hasSize(1);
		assertThat(orden.subtotal().centavos()).isEqualTo(10000);
		assertThat(orden.total().centavos()).isEqualTo(10000);
		// El mínimo de 5 kg manda: el peso facturable es 5000 g.
		assertThat(orden.lineas().get(0).pesoFacturable()).isEqualTo(new Peso(5000));
		// El lavado no comisiona.
		assertThat(orden.lineas().get(0).comision().centavos()).isZero();
	}

	@Test
	void lavadoConSeisPuntosDosKilosCobraElPrecioPorKilo() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)));

		assertThat(orden.total().centavos()).isEqualTo(12400);
		assertThat(orden.lineas().get(0).pesoFacturable()).isEqualTo(new Peso(6200));
	}

	@Test
	void expressConCincoPuntosCuatroKilosCobraElPrecioPorKilo() {
		Servicio express = express();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(express, express.variantes().getFirst(), 1, 5400)));

		assertThat(orden.total().centavos()).isEqualTo(16200);
	}

	@Test
	void secadoConCuatroKilosAplicaElMinimoDeSetentaYCincoPesos() {
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 4000)));

		assertThat(orden.total().centavos()).isEqualTo(7500);
	}

	@Test
	void secadoConCuatroPuntosNueveNueveKilosRedondeaYAplicaElMinimo() {
		// 1500 × 4999 / 1000 = 7498.5 → 7499; el mínimo de $75 manda.
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 4999)));

		assertThat(orden.total().centavos()).isEqualTo(7500);
	}

	@Test
	void secadoConCincoPuntosCeroCeroUnoKilosRedondeaElMedioCentavoHaciaArriba() {
		// 1500 × 5001 / 1000 = 7501.5 → 7502: el medio centavo sube.
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 5001)));

		assertThat(orden.total().centavos()).isEqualTo(7502);
	}

	@Test
	void secadoConCincoPuntosCuatroKilosCobraElPrecioPorKilo() {
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 5400)));

		assertThat(orden.total().centavos()).isEqualTo(8100);
	}

	// ------------------------------------------------- secado pendiente (ADR-056)

	@Test
	void elSecadoPendienteEntraConSubtotalCeroYFueraDelTotal() {
		Servicio lavado = lavado();
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(lavado, lavado.variantes().getFirst(), 1, 6200),
				lineaPendiente(secado, secado.variantes().getFirst())));

		// La línea pendiente no cobra, no pesa y no comisiona.
		assertThat(orden.lineas().get(1).subtotal().centavos()).isZero();
		assertThat(orden.lineas().get(1).pesoFacturable().gramos()).isZero();
		assertThat(orden.lineas().get(1).comision().centavos()).isZero();
		// El total es solo el lavado: el secado queda fuera (ADR-056).
		assertThat(orden.subtotal().centavos()).isEqualTo(12400);
		assertThat(orden.total().centavos()).isEqualTo(12400);
	}

	@Test
	void elSecadoPendienteComoUnicaLineaTambienSeAcepta() {
		// Límite: una orden con TODO el secado por pesar no tiene importe,
		// pero tampoco es un error: espera la báscula.
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(lineaPendiente(secado, secado.variantes().getFirst())));

		assertThat(orden.total().centavos()).isZero();
		assertThat(orden.iva().centavos()).isZero();
	}

	@Test
	void elSecadoPendienteConPesoCapturadoCobraElMinimoDeSetentaYCincoPesos() {
		// Con los kilos en la mano la marca ya no aplica:4 kg → bruto $60.00
		// → mínimo $75.00, igual que un secado normal.
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				new LineaOrden(secado, secado.variantes().getFirst(), 1, new Peso(4000), 0L, 1,
						true)));

		assertThat(orden.total().centavos()).isEqualTo(7500);
		assertThat(orden.lineas().get(0).pesoFacturable()).isEqualTo(new Peso(4000));

		// Por encima del mínimo manda el kilaje:7.5 kg → $112.50.
		OrdenCalculada pesada = CalculadoraOrden.calcular(List.of(
				new LineaOrden(secado, secado.variantes().getFirst(), 1, new Peso(7500), 0L, 1,
						true)));
		assertThat(pesada.total().centavos()).isEqualTo(11250);
	}

	@Test
	void laMarcaDePendienteEnOtroServicioSeRechaza() {
		// Ni otro POR_KG…
		Servicio lavado = lavado();
		LineaOrden lavadoMarcado = new LineaOrden(lavado, lavado.variantes().getFirst(), 1,
				Peso.CERO, 0L, 1, true);
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(lavadoMarcado)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("solo aplica al servicio Secado");

		// …ni un servicio por pieza, aunque traiga cantidad.
		Servicio tenis = tenis();
		LineaOrden piezaMarcada = new LineaOrden(tenis, tenis.variantes().getFirst(), 1,
				Peso.CERO, 0L, 1, true);
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(piezaMarcada)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("solo aplica al servicio Secado");
	}

	@Test
	void edredonKingsizeCobraElPrecioDeSuVariante() {
		Servicio edredon = edredon();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(edredon, variantePorNombre(edredon, "Kingsize"), 1, 0)));

		assertThat(orden.total().centavos()).isEqualTo(12000);
	}

	@Test
	void dosParesDeTenisMultiplicanElPrecioPorLaCantidad() {
		Servicio tenis = tenis();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(tenis, tenis.variantes().getFirst(), 2, 0)));

		assertThat(orden.total().centavos()).isEqualTo(20000);
	}

	@Test
	void planchadoConCincoNormalesUsaElTramoCincoAunqueLaVarianteNoTengaPrecio() {
		// El precio de la variante es 0: manda la tabla de tramos (ADR-049).
		Servicio planchado = planchado();
		assertThat(variantePorNombre(planchado, "Normal").precioCentavos()).isZero();

		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 5, 0)));

		assertThat(orden.total().centavos()).isEqualTo(7500);
	}

	@Test
	void planchadoConSeisNormalesUsaElTramoDeMediaDocena() {
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 6, 0)));

		assertThat(orden.total().centavos()).isEqualTo(7000);
	}

	@Test
	void planchadoConOnceNormalesUsaElTramoOnce() {
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 11, 0)));

		assertThat(orden.total().centavos()).isEqualTo(13500);
	}

	@Test
	void planchadoConDoceNormalesUsaElTramoDeDocena() {
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 12, 0)));

		assertThat(orden.total().centavos()).isEqualTo(12000);
	}

	@Test
	void planchadoConTreceNormalesSumaLaDocenaMasElTramoUno() {
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 13, 0)));

		// 12000 + 1500.
		assertThat(orden.total().centavos()).isEqualTo(13500);
	}

	@Test
	void planchadoConNueveNormalesYUnaGrandeSumaOnceUnidades() {
		// 9 normales (9 unidades) + 1 grande (2 unidades) = 11 → tramo 11.
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 9, 0),
				linea(planchado, variantePorNombre(planchado, "Grande"), 1, 0)));

		assertThat(orden.subtotal().centavos()).isEqualTo(13500);
		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(11045L, 2455L);
		// La suma del prorrateo es exacta.
		assertThat(orden.lineas().stream().mapToLong(l -> l.subtotal().centavos()).sum())
			.isEqualTo(13500);
		// Comisión lineal: 9 × $5 y 1 × $10 (la grande ya trae su precio de
		// comisión doble; no se multiplica por las 2 unidades de tramo).
		assertThat(orden.lineas()).extracting(l -> l.comision().centavos())
			.containsExactly(4500L, 1000L);
	}

	@Test
	void cincoNormalesMasUnEspecialSumanCientoTreintaYCincoSinMezclarElTramo() {
		// 5 normales → tramo 5 ($75); el especial es otro servicio POR_PIEZA
		// que no cuenta para el tramo: $60 fijos.
		Servicio planchado = planchado();
		Servicio especial = planchadoEspecial();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 5, 0),
				linea(especial, especial.variantes().getFirst(), 1, 0)));

		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(7500L, 6000L);
		assertThat(orden.total().centavos()).isEqualTo(13500);
		assertThat(orden.lineas()).extracting(l -> l.comision().centavos())
			.containsExactly(2500L, 3000L);
	}

	@Test
	void diezPiezasConGrandeMasUnEspecialSumanCientoNoventaYCinco() {
		Servicio planchado = planchado();
		Servicio especial = planchadoEspecial();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 9, 0),
				linea(planchado, variantePorNombre(planchado, "Grande"), 1, 0),
				linea(especial, especial.variantes().getFirst(), 1, 0)));

		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(11045L, 2455L, 6000L);
		assertThat(orden.total().centavos()).isEqualTo(19500);
		assertThat(orden.lineas()).extracting(l -> l.comision().centavos())
			.containsExactly(4500L, 1000L, 3000L);
	}

	@Test
	void unaOrdenDeCientoVeintePesosReportaIvaDeMilSeiscientosCincuentaYCinco() {
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 12, 0)));

		assertThat(orden.total().centavos()).isEqualTo(12000);
		// roundHalfUp(12000 × 16, 116) = 1655; el IVA está incluido y no se
		// suma al total.
		assertThat(orden.iva().centavos()).isEqualTo(1655);
	}

	@Test
	void costuraConMontoCapturadoCobraEseMonto() {
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(lineaCostura(15000)));

		assertThat(orden.subtotal().centavos()).isEqualTo(15000);
		assertThat(orden.total().centavos()).isEqualTo(15000);
	}

	@Test
	void laCosturaNoComisionaAunqueLaVarianteTraigaComision() {
		// El snapshot tolera una variante traída por el llamador, pero la
		// costura no comisiona: el monto capturado es todo lo que se cobra.
		Servicio costura = costura();
		VarianteServicio variante = variante(44, 9, "Único", 0, 3000L);
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(new LineaOrden(costura, variante, 1, Peso.CERO, 15000)));

		assertThat(orden.total().centavos()).isEqualTo(15000);
		assertThat(orden.lineas().get(0).comision().centavos()).isZero();
	}

	// ------------------------------------ límites, redondeo e IVA

	@Test
	void lavadoConCuatroPuntosNueveNueveKilosAplicaElMinimoDeCincoKilos() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 4999)));

		assertThat(orden.total().centavos()).isEqualTo(10000);
	}

	@Test
	void lavadoConCincoKilosExactosAplicaElMinimoDeCincoKilos() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 5000)));

		assertThat(orden.total().centavos()).isEqualTo(10000);
	}

	@Test
	void lavadoConCincoPuntosCuatroKilosCobraElPrecioPorKilo() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 5400)));

		assertThat(orden.total().centavos()).isEqualTo(10800);
	}

	@Test
	void secadoConCincoKilosExactosCobraSetentaYCincoPesos() {
		Servicio secado = secado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 5000)));

		// 1500 × 5000 / 1000 = 7500, justo el mínimo.
		assertThat(orden.total().centavos()).isEqualTo(7500);
	}

	@Test
	void elIvaDeLaOrdenNoEsLaSumaDeLosIvaDeLasLineas() {
		// Dos líneas de $60: el IVA por línea es 828, pero el de la orden es
		// el de $120 total: 1655, no 1656 (spec §7.1).
		Servicio almohada = almohada();
		VarianteServicio chica = variantePorNombre(almohada, "Chica");
		OrdenCalculada orden = CalculadoraOrden.calcular(
				List.of(linea(almohada, chica, 1, 0), linea(almohada, chica, 1, 0)));

		assertThat(orden.total().centavos()).isEqualTo(12000);
		assertThat(orden.lineas()).extracting(l -> l.iva().centavos())
			.containsExactly(828L, 828L);
		assertThat(orden.iva().centavos()).isEqualTo(1655);
		assertThat(orden.iva().centavos()).isNotEqualTo(828L + 828L);
	}

	// ------------------------------------------ prorrateo y comisión

	@Test
	void elProrrateoMixtoDeNormalYGrandeSumaElSubtotalExactoYLaComisionEsLineal() {
		// Normal (1 unidad) + Grande (2 unidades) = 3 → tramo 3 = $45.
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 1, 0),
				linea(planchado, variantePorNombre(planchado, "Grande"), 1, 0)));

		assertThat(orden.subtotal().centavos()).isEqualTo(4500);
		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(1500L, 3000L);
		assertThat(orden.lineas().stream().mapToLong(l -> l.subtotal().centavos()).sum())
			.isEqualTo(4500);
		// Comisión lineal por cantidad: $5 y $10. La grande paga $10 aunque
		// aporte 2 unidades de tramo; el descuento del tramo no la toca.
		assertThat(orden.lineas()).extracting(l -> l.comision().centavos())
			.containsExactly(500L, 1000L);
	}

	@Test
	void laUltimaLineaDeTramosAbsorbeLaDiferenciaDeRedondeoYLaComisionSeMantieneLineal() {
		// Cantidades 2, 2 y 3 (todas Normal) = 7 unidades → tramo 7 = $85.
		// El reparto justo de la última sería 8500 × 3/7 = 3642.86 → 3643,
		// pero recibe 3642: absorbe el −1 para que la suma cierre en 8500.
		Servicio planchado = planchado();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 2, 0),
				linea(planchado, variantePorNombre(planchado, "Normal"), 2, 0),
				linea(planchado, variantePorNombre(planchado, "Normal"), 3, 0)));

		assertThat(orden.subtotal().centavos()).isEqualTo(8500);
		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(2429L, 2429L, 3642L);
		assertThat(orden.lineas().stream().mapToLong(l -> l.subtotal().centavos()).sum())
			.isEqualTo(8500);
		// La comisión no sigue el redondeo: sigue siendo lineal por cantidad.
		assertThat(orden.lineas()).extracting(l -> l.comision().centavos())
			.containsExactly(1000L, 1000L, 1500L);
	}

	@ParameterizedTest
	@CsvSource({ "Individual, 9000", "Matrimonial, 11000", "Kingsize, 12000" })
	void losTamanosCobranElPrecioDeSuVariante(String nombre, long esperado) {
		Servicio edredon = edredon();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(edredon, variantePorNombre(edredon, nombre), 1, 0)));

		assertThat(orden.total().centavos()).isEqualTo(esperado);
	}

	@Test
	void elMultiplicadorDeLaLineaParticipaEnElSubtotalDeLaPieza() {
		// 6000 × 2 × 2 = 24000: sin el multiplicador el subtotal sería
		// 12000, así que el factor no es prescindible (spec §7.1).
		Servicio almohada = almohada();
		LineaOrden linea = new LineaOrden(almohada, variantePorNombre(almohada, "Chica"), 2,
				Peso.CERO, 0, 2);

		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(linea));

		assertThat(orden.total().centavos()).isEqualTo(24000);
	}

	@ParameterizedTest
	@CsvSource({ "POR_PIEZA, 3000, 5000", "POR_PIEZA, 5000, 5000", "POR_PIEZA, 7000, 7000",
			"POR_TAMANO, 3000, 5000", "POR_TAMANO, 7000, 7000" })
	void elMinimoEnCentavosAplicaPorDebajoIgualYPorEncimaDelPrecioDeLaPieza(TipoCalculo tipo,
			long precio, long esperado) {
		// Mínimo de $50: por debajo manda el mínimo, por encima manda el
		// precio y en el empate el resultado es el mismo.
		Servicio servicio = new Servicio(15, "CON_MINIMO", "Pieza con mínimo", tipo, 0, 5000, false,
				false, true, 15, List.of(variante(43, 15, "Único", precio, null)));

		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(servicio, servicio.variantes().getFirst(), 1, 0)));

		assertThat(orden.total().centavos()).isEqualTo(esperado);
	}

	@ParameterizedTest
	@CsvSource({ "3000, 5000", "5000, 5000", "7000, 7000" })
	void elMinimoEnCentavosAplicaPorDebajoIgualYPorEncimaDelMontoCapturado(long monto,
			long esperado) {
		// El precio variable también respeta el mínimo del servicio: por
		// debajo manda el mínimo, por encima manda el monto capturado.
		Servicio costura = new Servicio(16, "COSTURA_MIN", "Costura con mínimo",
				TipoCalculo.PRECIO_VARIABLE, 0, 5000, false, false, true, 16, List.of());
		LineaOrden linea = new LineaOrden(costura, null, 1, Peso.CERO, monto);

		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(linea));

		assertThat(orden.total().centavos()).isEqualTo(esperado);
	}

	@Test
	void dosServiciosDeTramosSeCalculanPorSeparado() {
		Servicio planchado = planchado();
		Servicio otro = planchadoConOtroId();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 5, 0),
				linea(otro, variantePorNombre(otro, "Normal"), 5, 0)));

		// Cada servicio busca su tramo con sus propias unidades.
		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(7500L, 7500L);
		assertThat(orden.total().centavos()).isEqualTo(15000);
	}

	@Test
	void lasLineasDeTramosPuedenEstarSeparadasPorOtroServicio() {
		// Planchado, lavado y otra línea de planchado: el agrupado por
		// servicio junta las líneas 1 y 3 pese al lavado en medio.
		Servicio planchado = planchado();
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(planchado, variantePorNombre(planchado, "Normal"), 3, 0),
				linea(lavado, lavado.variantes().getFirst(), 1, 6200),
				linea(planchado, variantePorNombre(planchado, "Normal"), 2, 0)));

		// 3 + 2 = 5 unidades → tramo 5 = $75, repartido 3:2.
		assertThat(orden.lineas()).extracting(l -> l.subtotal().centavos())
			.containsExactly(4500L, 12400L, 3000L);
		assertThat(orden.total().centavos()).isEqualTo(19900);
	}

	// --------------------------------------------------- ahorro y domicilio

	@Test
	void elTotalRestaElAhorroYSumaElDomicilio() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), 1000, 500);

		assertThat(orden.subtotal().centavos()).isEqualTo(12400);
		assertThat(orden.ahorro().centavos()).isEqualTo(1000);
		assertThat(orden.domicilio().centavos()).isEqualTo(500);
		assertThat(orden.total().centavos()).isEqualTo(11900);
		// roundHalfUp(11900 × 16, 116) = 1641.
		assertThat(orden.iva().centavos()).isEqualTo(1641);
	}

	@Test
	void unAhorroIgualAlSubtotalDejaElTotalYElIvaEnCero() {
		// Límite exacto: el ahorro cubre todo el subtotal y el total es 0,
		// no un rechazo.
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), 12400, 0);

		assertThat(orden.subtotal().centavos()).isEqualTo(12400);
		assertThat(orden.total().centavos()).isZero();
		assertThat(orden.iva().centavos()).isZero();
	}

	@Test
	void porDefectoElAhorroYElDomicilioValenCero() {
		Servicio lavado = lavado();
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)));

		assertThat(orden.ahorro().centavos()).isZero();
		assertThat(orden.domicilio().centavos()).isZero();
		assertThat(orden.total().centavos()).isEqualTo(orden.subtotal().centavos());
	}

	@Test
	void elPesoFacturableAplicaElMinimoDelServicioSoloEnLavado() {
		Servicio lavado = lavado();
		Servicio secado = secado();
		Servicio tenis = tenis();
		OrdenCalculada orden = CalculadoraOrden.calcular(List.of(
				linea(lavado, lavado.variantes().getFirst(), 1, 3000),
				linea(secado, secado.variantes().getFirst(), 1, 4000),
				linea(tenis, tenis.variantes().getFirst(), 1, 0)));

		assertThat(orden.lineas()).extracting(LineaCalculada::pesoFacturable)
			.containsExactly(new Peso(5000), new Peso(4000), Peso.CERO);
	}

	// ------------------------------------------------ validaciones §7.1.1

	@Test
	void unaOrdenSinLineasSeRechaza() {
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("al menos una línea");
	}

	@Test
	void unaListaNulaSeRechazaComoErrorDeProgramacion() {
		assertThatThrownBy(() -> CalculadoraOrden.calcular(null))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void unaLineaNulaEnLaListaSeRechazaComoErrorDeProgramacion() {
		assertThatThrownBy(() -> CalculadoraOrden.calcular(Arrays.asList((LineaOrden) null)))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void unServicioDesactivadoSeRechaza() {
		Servicio inactivo = new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG,
				5000, 0, false, true, false, 1,
				List.of(variante(11, 1, "Normal", 2000, null)));

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(inactivo, inactivo.variantes().getFirst(), 1, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("desactivado");
	}

	@Test
	void unaVarianteDesactivadaSeRechaza() {
		Servicio lavado = lavado();
		VarianteServicio desactivada = new VarianteServicio(11, 1, "Normal", 2000, null, false,
				false, false);

		assertThatThrownBy(
				() -> CalculadoraOrden.calcular(List.of(linea(lavado, desactivada, 1, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("desactivada");
	}

	@Test
	void unaVarianteQueNoPerteneceAlServicioSeRechaza() {
		Servicio lavado = lavado();
		VarianteServicio ajena = variante(99, 99, "Ajena", 2000, null);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(lavado, ajena, 1, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no pertenece al servicio");
	}

	@Test
	void unPrecioDeVarianteNegativoSeRechaza() {
		Servicio lavado = lavado();
		VarianteServicio negativa = new VarianteServicio(11, 1, "Normal", -100, null, false, false,
				true);

		assertThatThrownBy(
				() -> CalculadoraOrden.calcular(List.of(linea(lavado, negativa, 1, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("precio de la variante");
	}

	@Test
	void unMinimoDeCobroNegativoSeRechaza() {
		Servicio secado = new Servicio(3, "SECADO", "Secado", TipoCalculo.POR_KG, 0, -7500, false,
				false, true, 3, List.of(variante(13, 3, "Normal", 1500, null)));

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 4000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("mínimo de cobro");
	}

	@Test
	void unMinimoDePesoNegativoSeRechaza() {
		Servicio lavado = new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG, -1, 0,
				false, true, true, 1, List.of(variante(11, 1, "Normal", 2000, null)));

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("mínimo de peso");
	}

	@Test
	void unaComisionNegativaSeRechaza() {
		Servicio planchado = planchado();
		VarianteServicio negativa = new VarianteServicio(20, 7, "Normal", 0, -500L, false, false,
				true, 1);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(planchado, negativa, 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("comisión");
	}

	@Test
	void unMontoCapturadoNegativoSeRechaza() {
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(lineaCostura(-100))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("monto capturado no puede ser negativo");
	}

	@Test
	void unMontoCapturadoCeroSeRechaza() {
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(lineaCostura(0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("debe ser mayor que cero");
	}

	@Test
	void unaLineaDePrecioVariableConCantidadDistintaDeUnoSeRechaza() {
		Servicio costura = costura();
		LineaOrden linea = new LineaOrden(costura, null, 2, Peso.CERO, 15000);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("cantidad debe ser 1");
	}

	@Test
	void unaLineaDePrecioVariableConPesoSeRechaza() {
		Servicio costura = costura();
		LineaOrden linea = new LineaOrden(costura, null, 1, new Peso(500), 15000);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("peso debe ser cero");
	}

	@Test
	void unLavadoSinPesoSeRechaza() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("peso mayor que cero");
	}

	@Test
	void unExpressSinPesoSeRechaza() {
		Servicio express = express();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(express, express.variantes().getFirst(), 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("peso mayor que cero");
	}

	@Test
	void unSecadoSinPesoSeRechazaAunqueTengaMinimoPorMonto() {
		// Cero kilos se rechaza aunque el mínimo del secado sea de $75.
		Servicio secado = secado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(secado, secado.variantes().getFirst(), 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("peso mayor que cero");
	}

	@Test
	void laLineaPorKiloSoloAceptaCantidadUno() {
		// Spec §7.1: en POR_KG manda el peso y la cantidad es 1; una
		// cantidad distinta multiplicaría la comisión por kilos.
		Servicio lavado = lavado();
		VarianteServicio normal = lavado.variantes().getFirst();

		// 1 es el único valor válido.
		OrdenCalculada orden = CalculadoraOrden
			.calcular(List.of(linea(lavado, normal, 1, 6200)));
		assertThat(orden.total().centavos()).isEqualTo(12400);

		// 0 lo rechaza la validación general de cantidad.
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(lavado, normal, 0, 6200))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("La cantidad");

		// 2 lo rechaza la regla específica de POR_KG.
		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(lavado, normal, 2, 6200))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("cantidad debe ser 1");
	}

	@Test
	void unaPiezaConCantidadCeroSeRechaza() {
		Servicio tenis = tenis();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(tenis, tenis.variantes().getFirst(), 0, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("La cantidad");
	}

	@Test
	void unaPiezaConPesoSeRechaza() {
		Servicio tenis = tenis();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(tenis, tenis.variantes().getFirst(), 1, 500))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("peso debe ser cero");
	}

	@Test
	void unaLineaPorKiloSinVarianteSeRechaza() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(lavado, null, 1, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("requiere elegir una variante");
	}

	@Test
	void unaLineaPorPiezaSinVarianteSeRechaza() {
		Servicio tenis = tenis();

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(tenis, null, 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("requiere elegir una variante");
	}

	@Test
	void unaLineaDePlanchadoSinVarianteSeRechaza() {
		// Sin variante no hay unidades de tramo que contar.
		Servicio planchado = planchado();

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(planchado, null, 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("requiere elegir una variante");
	}

	@Test
	void unaLineaDePlanchadoConPesoSeRechaza() {
		Servicio planchado = planchado();

		assertThatThrownBy(() -> CalculadoraOrden.calcular(
				List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 1, 500))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("por tramos");
	}

	@Test
	void unPlanchadoSinTramosActivosSeRechaza() {
		Servicio completo = planchado();
		List<Tramo> inactivos = new ArrayList<>(completo.tramos().size());
		for (Tramo tramo : completo.tramos()) {
			inactivos.add(new Tramo(tramo.id(), tramo.servicioId(), tramo.desde(), tramo.hasta(),
					tramo.precioTotalCentavos(), false, tramo.orden()));
		}
		Servicio planchado = new Servicio(completo.id(), completo.codigo(), completo.nombre(),
				completo.tipo(), completo.minimoGramos(), completo.minimoCentavos(),
				completo.requiereAutorizacion(), completo.permitePromocion(), completo.activo(),
				completo.orden(), completo.variantes(), inactivos);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(
				List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 5, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("tramo activo");
	}

	@Test
	void unPlanchadoSinTramoQueContengaLasUnidadesSeRechaza() {
		// Tabla incompleta (1 a 5) y 7 unidades: ningún tramo activo las
		// contiene.
		Servicio completo = planchado();
		List<Tramo> parcial = completo.tramos().subList(0, 5);
		Servicio planchado = new Servicio(completo.id(), completo.codigo(), completo.nombre(),
				completo.tipo(), completo.minimoGramos(), completo.minimoCentavos(),
				completo.requiereAutorizacion(), completo.permitePromocion(), completo.activo(),
				completo.orden(), completo.variantes(), parcial);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(
				List.of(linea(planchado, variantePorNombre(planchado, "Normal"), 7, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("tramo activo");
	}

	@Test
	void unPlanchadoSinTablaDeTramosSeRechazaPorSubtotalCero() {
		// Sin filas de tramo el servicio cae al cálculo por pieza y su variante
		// no tiene precio: el subtotal sería 0, que la regla rechaza.
		Servicio completo = planchado();
		Servicio sinTabla = new Servicio(completo.id(), completo.codigo(), completo.nombre(),
				completo.tipo(), completo.minimoGramos(), completo.minimoCentavos(),
				completo.requiereAutorizacion(), completo.permitePromocion(), completo.activo(),
				completo.orden(), completo.variantes(), List.of());

		assertThatThrownBy(() -> CalculadoraOrden.calcular(
				List.of(linea(sinTabla, variantePorNombre(sinTabla, "Normal"), 5, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("subtotal de la línea 1");
	}

	@Test
	void porArticuloNoSePuedeFacturarEnFaseUno() {
		// Aunque esté activo en el catálogo, el dominio lo rechaza.
		LineaOrden linea = new LineaOrden(articulo(), null, 1, Peso.CERO, 0);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no está implementada");
	}

	@Test
	void domicilioKmNoSePuedeFacturarEnFaseUno() {
		LineaOrden linea = new LineaOrden(domicilio(), null, 1, Peso.CERO, 0);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no es una línea de la orden");
	}

	@Test
	void unTipoNoDisponibleConTramosSeRechazaAntesDeCalcular() {
		// Un DOMICILIO_KM con tabla de tramos: sin el rechazo previo entraría
		// a la rama de tramos y cobraría dinero. Debe salir con el motivo del
		// tipo, no calcular (spec §7.1.1).
		Servicio domicilioConTramos = new Servicio(10, "DOMICILIO", "Servicio a domicilio",
				TipoCalculo.DOMICILIO_KM, 0, 3000, false, false, true, 10,
				List.of(variante(45, 10, "Único", 1000, null)), tramos(10));
		LineaOrden linea = linea(domicilioConTramos, domicilioConTramos.variantes().getFirst(), 1,
				0);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no es una línea de la orden");
	}

	@Test
	void unSubtotalDeLineaCeroSeRechaza() {
		// Variante a precio 0 sin mínimo: el subtotal sería 0 (spec §7.1).
		Servicio almohada = almohada();
		VarianteServicio sinPrecio = new VarianteServicio(18, 6, "Chica", 0, null, false, false,
				true);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea(almohada, sinPrecio, 1, 0))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("subtotal de la línea 1");
	}

	@Test
	void unaCantidadCeroSeRechazaEnCualquierTipo() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 0, 3000))))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("La cantidad");
	}

	@Test
	void unMultiplicadorCeroSeRechaza() {
		Servicio lavado = lavado();
		LineaOrden linea = new LineaOrden(lavado, lavado.variantes().getFirst(), 1, new Peso(3000),
				0, 0);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("multiplicador");
	}

	// --------------------------------------- desbordes como rechazo

	@Test
	void unDesbordeDeMultiplicacionSeRechazaComoReglaDeNegocio() {
		// Precio enorme × cantidad: el producto no cabe en un long y no se
		// devuelve un monto parcial.
		Servicio servicio = new Servicio(13, "CARO", "Servicio caro", TipoCalculo.POR_PIEZA, 0, 0,
				false, false, true, 13,
				List.of(new VarianteServicio(41, 13, "Único", Long.MAX_VALUE / 2, null, false,
						false, true)));
		LineaOrden linea = linea(servicio, servicio.variantes().getFirst(), 3, 0);

		assertThatThrownBy(() -> CalculadoraOrden.calcular(List.of(linea)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("exceden el rango");
	}

	@Test
	void unDesbordeAlSumarLosSubtotalesSeRechazaComoReglaDeNegocio() {
		// Cada línea cabe por sí sola, pero la suma de la orden no.
		Servicio servicio = new Servicio(14, "CARO", "Servicio caro", TipoCalculo.POR_PIEZA, 0, 0,
				false, false, true, 14,
				List.of(new VarianteServicio(42, 14, "Único", 250_000_000_000_000_000L, null,
						false, false, true)));
		List<LineaOrden> lineas = new ArrayList<>();
		for (int i = 0; i < 40; i++) {
			lineas.add(linea(servicio, servicio.variantes().getFirst(), 1, 0));
		}

		assertThatThrownBy(() -> CalculadoraOrden.calcular(lineas))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("exceden el rango");
	}

	@Test
	void unDomicilioQueDesbordaElTotalSeRechazaComoReglaDeNegocio() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), 0,
					Long.MAX_VALUE))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("exceden el rango");
	}

	// ------------------------------------- ahorro y domicilio inválidos

	@Test
	void unAhorroNegativoSeRechaza() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), -1, 0))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("ahorro no puede ser negativo");
	}

	@Test
	void unDomicilioNegativoSeRechaza() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), 0, -1))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("domicilio no puede ser negativo");
	}

	@Test
	void unAhorroMayorQueElSubtotalSeRechaza() {
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), 20000, 0))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no puede superar el subtotal");
	}

	@Test
	void unAhorroMayorQueElSubtotalSeRechazaAunqueElDomicilioCompense() {
		// 12400 − 20000 + 10000 daría 2400, un total "positivo": el ahorro
		// sigue siendo mayor que el subtotal y se rechaza directamente.
		Servicio lavado = lavado();

		assertThatThrownBy(() -> CalculadoraOrden
			.calcular(List.of(linea(lavado, lavado.variantes().getFirst(), 1, 6200)), 20000,
					10000))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no puede superar el subtotal");
	}

	// ------------------------------------------------------------ catálogo

	private static Servicio lavado() {
		return new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG, 5000, 0, false,
				true, true, 1, List.of(variante(11, 1, "Normal", 2000, null)));
	}

	private static Servicio express() {
		return new Servicio(2, "EXPRESS", "Lavado express", TipoCalculo.POR_KG, 5000, 0, false,
				false, true, 2, List.of(variante(12, 2, "Normal", 3000, null)));
	}

	private static Servicio secado() {
		return new Servicio(3, "SECADO", "Secado", TipoCalculo.POR_KG, 0, 7500, false, false, true,
				3, List.of(variante(13, 3, "Normal", 1500, null)));
	}

	private static Servicio edredon() {
		return new Servicio(4, "EDREDON", "Edredón", TipoCalculo.POR_TAMANO, 0, 0, false, false,
				true, 4,
				List.of(variante(14, 4, "Individual", 9000, null),
						variante(15, 4, "Matrimonial", 11000, null),
						variante(16, 4, "Kingsize", 12000, null)));
	}

	private static Servicio tenis() {
		return new Servicio(5, "TENIS", "Tenis", TipoCalculo.POR_PIEZA, 0, 0, false, false, true, 5,
				List.of(variante(17, 5, "Único", 10000, null)));
	}

	private static Servicio almohada() {
		return new Servicio(6, "ALMOHADA", "Almohada", TipoCalculo.POR_PIEZA, 0, 0, false, false,
				true, 6,
				List.of(variante(18, 6, "Chica", 6000, null),
						variante(19, 6, "Grande", 8000, null)));
	}

	/** Planchado con la tabla de la spec §5.6 y sus variantes sin precio. */
	private static Servicio planchado() {
		return planchado(7, 20);
	}

	/** Un segundo servicio de tramos, para probar el agrupado por servicio. */
	private static Servicio planchadoConOtroId() {
		return planchado(12, 31);
	}

	private static Servicio planchado(long servicioId, long varianteId) {
		return new Servicio(servicioId, "PLANCHADO", "Planchado", TipoCalculo.POR_PIEZA_GRANDE, 0,
				0, false, false, true, (int) servicioId,
				List.of(varianteTramo(varianteId, servicioId, "Normal", 500L, 1),
						varianteTramo(varianteId + 1, servicioId, "Grande", 1000L, 2)),
				tramos(servicioId));
	}

	private static Servicio planchadoEspecial() {
		return new Servicio(8, "PLANCHADO_ESPECIAL", "Planchado especial", TipoCalculo.POR_PIEZA,
				0, 0, true, false, true, 8,
				List.of(variante(22, 8, "Único", 6000, 3000L)));
	}

	private static Servicio costura() {
		return new Servicio(9, "COSTURA", "Costura", TipoCalculo.PRECIO_VARIABLE, 0, 0, true,
				false, true, 9, List.of());
	}

	/**
	 * DOMICILIO y POR_ARTICULO se prueban activos a propósito: aunque el
	 * catálogo los desactive (V4), el dominio debe rechazarlos igual.
	 */
	private static Servicio domicilio() {
		return new Servicio(10, "DOMICILIO", "Servicio a domicilio", TipoCalculo.DOMICILIO_KM, 0,
				3000, false, false, true, 10, List.of());
	}

	private static Servicio articulo() {
		return new Servicio(11, "ARTICULO", "Artículo de tintorería", TipoCalculo.POR_ARTICULO, 0,
				0, false, false, true, 11, List.of());
	}

	// ------------------------------------------------------------- apoyo

	private static VarianteServicio variante(long id, long servicioId, String nombre, long precio,
			Long comision) {
		return new VarianteServicio(id, servicioId, nombre, precio, comision, false, false, true);
	}

	/** Variante de tramos: sin precio propio, con su comisión y unidades. */
	private static VarianteServicio varianteTramo(long id, long servicioId, String nombre,
			Long comision, int unidadesTramo) {
		return new VarianteServicio(id, servicioId, nombre, 0, comision, unidadesTramo > 1, false,
				true, unidadesTramo);
	}

	private static List<Tramo> tramos(long servicioId) {
		List<Tramo> tramos = new ArrayList<>(PRECIOS_TRAMOS.length);
		for (int i = 0; i < PRECIOS_TRAMOS.length; i++) {
			tramos.add(new Tramo(i + 1, servicioId, i + 1, i + 1, PRECIOS_TRAMOS[i], true, i + 1));
		}
		return tramos;
	}

	private static VarianteServicio variantePorNombre(Servicio servicio, String nombre) {
		return servicio.variantes().stream()
			.filter(variante -> variante.nombre().equals(nombre))
			.findFirst()
			.orElseThrow();
	}

	private static LineaOrden linea(Servicio servicio, VarianteServicio variante, int cantidad,
			int gramos) {
		return new LineaOrden(servicio, variante, cantidad, new Peso(gramos), 0L);
	}

	/** Línea «por pesar en seco»: marca puesta y peso 0 (ADR-056). */
	private static LineaOrden lineaPendiente(Servicio servicio, VarianteServicio variante) {
		return new LineaOrden(servicio, variante, 1, Peso.CERO, 0L, 1, true);
	}

	/** Línea de costura: sin variante, con el monto capturado. */
	private static LineaOrden lineaCostura(long montoCentavos) {
		return new LineaOrden(costura(), null, 1, Peso.CERO, montoCentavos);
	}

}
