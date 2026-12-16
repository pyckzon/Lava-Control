package com.lavacontrol.order.web;

import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.Tramo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.order.LineaCalculada;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.OrdenCalculada;
import com.lavacontrol.order.EstadoServicio;
import com.lavacontrol.order.OrdenItem;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.Peso;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reglas puras de {@link NotaBotones} (ADR-055 y ADR-056): lectura de la nota
 * posteada y de los ítems persistidos, descripciones derivadas, errores por
 * celda, etiquetas de carga, avisos de mínimo y banner de tramos. Pruebas
 * unitarias sin Spring y deterministas.
 */
class NotaBotonesTest {

	// ------------------------------------------------------------ posteado

	@Test
	void dePosteadoConvierteFilasYDerivaLaDescripcionDeCadaTipo() {
		Servicio lavado = lavado();
		Servicio tenis = tenis();
		Servicio costura = costura();
		NotaBotones botones = new NotaBotones(List.of(lavado, tenis, costura));

		NotaBotones.Nota nota = botones.dePosteado(List.of(
				fila("1", "11", "1", "6.2", "2", "0", "ignorada"),
				fila("5", "17", "2", "0", "1", "0", ""),
				fila("9", "", "1", "0", "1", "150.00", " Ajuste de falda ")));

		assertThat(nota.errores()).isEmpty();
		assertThat(nota.filas()).hasSize(3);
		assertThat(nota.filas().get(0).descripcion()).isEqualTo("Lavado de ropa 6.2 kg");
		assertThat(nota.filas().get(1).descripcion()).isEqualTo("Tenis Único x 2");
		assertThat(nota.filas().get(2).descripcion()).isEqualTo("Ajuste de falda");
		assertThat(nota.filas().get(0).precioUnitario()).isEqualTo("$20.00/kg");
		assertThat(nota.filas().get(1).precioUnitario()).isEqualTo("$100.00");
		assertThat(nota.filas().get(2).precioUnitario()).isEqualTo("A convenir");
		assertThat(nota.lineas()).hasSize(3);
		assertThat(nota.lineas().get(0).pesoGramos()).isEqualTo(6200);
		assertThat(nota.lineas().get(0).cargas()).isEqualTo(2);
		assertThat(nota.lineas().get(1).cantidad()).isEqualTo(2);
		assertThat(nota.lineas().get(2).montoCentavos()).isEqualTo(15000);
		assertThat(nota.lineas().get(2).descripcion()).isEqualTo("Ajuste de falda");
		assertThat(nota.activas()).containsExactly(0, 1, 2);
		assertThat(nota.etiquetas()).containsExactly("Carga 1", null, null);
	}

	@Test
	void dePosteadoOmiteLaFilaVaciaYAnotaElErrorDeLaCeldaInvalida() {
		NotaBotones botones = new NotaBotones(List.of(lavado(), costura()));

		NotaBotones.Nota vacia = botones.dePosteado(List.of(
				fila(null, null, null, null, null, null, null)));
		assertThat(vacia.filas()).isEmpty();
		assertThat(vacia.lineas()).isEmpty();
		assertThat(vacia.errores()).isEmpty();

		NotaBotones.Nota montoInvalido = botones.dePosteado(List.of(
				fila("9", "", "1", "0", "1", "abc", "Ajuste")));
		assertThat(montoInvalido.lineas()).isEmpty();
		assertThat(montoInvalido.errores())
			.containsEntry("lineas[0].montoCentavos", "El monto debe ser un número.");

		NotaBotones.Nota montoCero = botones.dePosteado(List.of(
				fila("9", "", "1", "0", "1", "0", "Ajuste")));
		assertThat(montoCero.lineas()).isEmpty();
		assertThat(montoCero.errores())
			.containsEntry("lineas[0].montoCentavos", "Escriba el monto del servicio.");

		NotaBotones.Nota sinDescripcion = botones.dePosteado(List.of(
				fila("9", "", "1", "0", "1", "150.00", "  ")));
		assertThat(sinDescripcion.lineas()).isEmpty();
		assertThat(sinDescripcion.errores()).containsEntry("lineas[0].descripcion",
				"Escriba la descripción del servicio.");
		assertThat(sinDescripcion.filas()).hasSize(1);
	}

	@Test
	void dePosteadoConServicioDesconocidoOFilaSinServicioAnotaElResumen() {
		NotaBotones botones = new NotaBotones(List.of(lavado()));

		NotaBotones.Nota desconocido = botones.dePosteado(List.of(
				fila("999", null, "1", "0", "1", null, null)));
		assertThat(desconocido.errores()).containsEntry("lineas", "Servicio no encontrado.");
		assertThat(desconocido.filas()).isEmpty();

		NotaBotones.Nota sinServicio = botones.dePosteado(List.of(
				fila(null, null, null, "6.2", null, null, null)));
		assertThat(sinServicio.errores())
			.containsEntry("lineas", "La fila 1 debe indicar un servicio.");
	}

	@Test
	void elSecadoPendienteProduceLineaConPesoCeroYEtiquetaPorPesar() {
		Servicio secado = secado();
		NotaBotones botones = new NotaBotones(List.of(lavado(), secado));
		FormularioLinea pendiente = fila("3", "13", "1", "", "1", null, null);
		pendiente.setPendiente(true);

		NotaBotones.Nota nota = botones.dePosteado(List.of(
				fila("1", "11", "1", "6.2", "2", null, null),
				pendiente));

		assertThat(nota.errores()).isEmpty();
		assertThat(nota.lineas()).hasSize(2);
		assertThat(nota.lineas().get(1).pendiente()).isTrue();
		assertThat(nota.lineas().get(1).pesoGramos()).isZero();
		assertThat(nota.filas().get(1).porPesar()).isTrue();
		assertThat(nota.etiquetas()).containsExactly("Carga 1", "Por pesar");
		assertThat(botones.porPesar(nota)).containsExactly(1);
	}

	// --------------------------------------------- ítems persistidos (L2)

	@Test
	void deItemsNoResuelveUnaVarianteQuePerteneceAOtroServicio() {
		Servicio lavado = lavado();
		Servicio tenis = tenis();
		OrdenItem item = new OrdenItem(0, 1, 1, lavado.id(), 17L,
				"Lavado de ropa 6.2 kg", 1, new Peso(6200), new Peso(6200), 2,
				new Dinero(2000), 1, new Dinero(12400), Dinero.CERO, false, Dinero.CERO, EstadoServicio.RECIBIDO, null, null);

		NotaBotones.Nota nota = new NotaBotones(List.of(lavado, tenis))
			.deItems(List.of(item));

		assertThat(nota.filas()).hasSize(1);
		// 17 es la variante «Único» de Tenis, no de Lavado: se ignora.
		assertThat(nota.filas().get(0).variante()).isEmpty();
		assertThat(nota.filas().get(0).precioUnitario()).isEqualTo("—");
		assertThat(nota.filas().get(0).peso()).isEqualTo("6.200");
		assertThat(nota.filas().get(0).cargas()).isEqualTo("2");
		assertThat(nota.lineas()).hasSize(1);
	}

	@Test
	void deItemsPrecargaCosturaConMontoYDescripcionPersistidos() {
		Servicio costura = costura();
		OrdenItem item = new OrdenItem(0, 1, 1, costura.id(), null,
				"Ajuste de falda", 1, Peso.CERO, Peso.CERO, 1,
				new Dinero(15000), 1, new Dinero(15000), Dinero.CERO, false, Dinero.CERO, EstadoServicio.RECIBIDO, 1L, null);

		NotaBotones.Nota nota = new NotaBotones(List.of(costura)).deItems(List.of(item));

		assertThat(nota.filas()).hasSize(1);
		assertThat(nota.filas().get(0).descripcion()).isEqualTo("Ajuste de falda");
		assertThat(nota.filas().get(0).monto()).isEqualTo("150.00");
		assertThat(nota.filas().get(0).precioUnitario()).isEqualTo("A convenir");
		assertThat(nota.lineas().get(0).montoCentavos()).isEqualTo(15000);
	}

	// ---------------------------------------------------- avisos y tramos

	@Test
	void avisosMarcaElMinimoPorPesoYPorMontoYLoOmiteEnElSecadoPendiente() {
		Servicio lavado = lavado();
		Servicio secado = secado();
		NotaBotones botones = new NotaBotones(List.of(lavado, secado));
		NotaBotones.Nota nota = botones.dePosteado(List.of(
				fila("1", "11", "1", "3", "1", null, null),
				fila("3", "13", "1", "4", "1", null, null)));

		OrdenCalculada calculada = new OrdenCalculada(List.of(
				new LineaCalculada(new Dinero(10000), new Peso(5000), Dinero.CERO,
						Dinero.CERO),
				new LineaCalculada(new Dinero(7500), new Peso(4000), Dinero.CERO,
						Dinero.CERO)),
				new Dinero(17500), Dinero.CERO, Dinero.CERO, new Dinero(17500),
				new Dinero(2414));

		Map<Integer, String> avisos = botones.avisos(nota, calculada);
		assertThat(avisos).containsEntry(0, "Se cobra el mínimo de 5 kg");
		assertThat(avisos).containsEntry(1, "Se cobra el mínimo de $75.00");

		// Secado «por pesar en seco»: sin kilos no hay mínimo que avisar.
		NotaBotones.Nota conPendiente = botones.dePosteado(List.of(
				fila("1", "11", "1", "3", "1", null, null),
				pendienteSecado()));
		OrdenCalculada pendiente = new OrdenCalculada(List.of(
				new LineaCalculada(new Dinero(10000), new Peso(5000), Dinero.CERO,
						Dinero.CERO),
				new LineaCalculada(Dinero.CERO, Peso.CERO, Dinero.CERO, Dinero.CERO)),
				new Dinero(10000), Dinero.CERO, Dinero.CERO, new Dinero(10000),
				new Dinero(1379));
		assertThat(botones.avisos(conPendiente, pendiente)).containsOnlyKeys(0);
	}

	@Test
	void bannerTramoSumaUnidadesSoloDeVariantesDelMismoServicio() {
		Servicio planchado = planchado();
		Servicio tenis = tenis();
		NotaBotones botones = new NotaBotones(List.of(planchado, tenis));

		String banner = botones.bannerTramo(List.of(
				new LineaSolicitada(planchado.id(), 20L, 1, 0, 1, "Normal"),
				new LineaSolicitada(planchado.id(), 21L, 1, 0, 1, "Grande")));
		assertThat(banner).isEqualTo("Llevas 3 unidades = $45.00");

		// L2: la variante 17 es de Tenis y no cuenta para el tramo de Planchado.
		assertThat(botones.bannerTramo(List.of(
				new LineaSolicitada(planchado.id(), 17L, 1, 0, 1, "Ajena")))).isNull();
		assertThat(botones.bannerTramo(List.of())).isNull();
	}

	// ------------------------------------------------------------- apoyo

	private static FormularioLinea fila(String servicioId, String varianteId, String cantidad,
			String peso, String cargas, String monto, String descripcion) {
		FormularioLinea fila = new FormularioLinea();
		fila.setServicioId(servicioId);
		fila.setVarianteId(varianteId);
		fila.setCantidad(cantidad);
		fila.setPesoGramos(peso);
		fila.setCargas(cargas);
		fila.setMontoCentavos(monto);
		fila.setDescripcion(descripcion);
		return fila;
	}

	private static FormularioLinea pendienteSecado() {
		FormularioLinea fila = fila("3", "13", "1", "", "1", null, null);
		fila.setPendiente(true);
		return fila;
	}

	private static Servicio lavado() {
		return new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG, 5000, 0,
				false, true, true, 1,
				List.of(variante(11, 1, "Normal", 2000)));
	}

	private static Servicio secado() {
		return new Servicio(3, "SECADO", "Secado", TipoCalculo.POR_KG, 0, 7500, false, false,
				true, 3, List.of(variante(13, 3, "Normal", 1500)));
	}

	private static Servicio tenis() {
		return new Servicio(5, "TENIS", "Tenis", TipoCalculo.POR_PIEZA, 0, 0, false, false,
				true, 5, List.of(variante(17, 5, "Único", 10000)));
	}

	private static Servicio costura() {
		return new Servicio(9, "COSTURA", "Costura", TipoCalculo.PRECIO_VARIABLE, 0, 0,
				true, false, true, 9, List.of());
	}

	private static Servicio planchado() {
		return new Servicio(7, "PLANCHADO", "Planchado", TipoCalculo.POR_PIEZA_GRANDE, 0, 0,
				false, false, true, 7,
				List.of(new VarianteServicio(20, 7, "Normal", 0, 500L, false, false, true, 1),
						new VarianteServicio(21, 7, "Grande", 0, 1000L, true, false, true, 2)),
				List.of(new Tramo(1, 7, 1, 1, 1500, true, 1),
						new Tramo(2, 7, 2, 2, 3000, true, 2),
						new Tramo(3, 7, 3, 3, 4500, true, 3)));
	}

	private static VarianteServicio variante(long id, long servicioId, String nombre,
			long precio) {
		return new VarianteServicio(id, servicioId, nombre, precio, null, false, false, true);
	}

}
