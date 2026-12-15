package com.lavacontrol.order.web;

import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.Tramo;
import com.lavacontrol.catalogo.VarianteServicio;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Botones de captura derivados del catálogo vendible (ADR-055): grupos,
 * gramática por tipo de cálculo y variante por defecto del panel de kilos.
 * Unitarias, sin Spring y deterministas.
 */
class MenuBotonesTest {

	@Test
	void porKiloEligeLaPrimeraVarianteVendibleYNoUnaActivaConPrecioCero() {
		// L3: una variante activa con precio 0 es borrador; el panel de kilos
		// debe usar la primera que se puede cobrar.
		Servicio lavado = new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG,
				5000, 0, false, true, true, 1,
				List.of(variante(11, 1, "Sin precio", 0, true),
						variante(14, 1, "Inactiva", 4000, false),
						variante(12, 1, "Normal", 2000, true),
						variante(13, 1, "Extra", 3000, true)));
		MenuBotones menu = new MenuBotones(List.of(lavado));

		MenuBotones.ServicioMenu servicio = menu.servicio(1);

		assertThat(servicio).isNotNull();
		assertThat(servicio.esKilos()).isTrue();
		assertThat(servicio.varianteId()).isEqualTo(12L);
		assertThat(servicio.grupo()).isEqualTo("lavado");
		assertThat(servicio.ayuda()).isEqualTo("Se cobra un mínimo de 5 kg.");
		assertThat(servicio.etiquetaPeso()).isEqualTo("Kilos");
		assertThat(servicio.variantes()).isEmpty();
	}

	@Test
	void unServicioPorKiloSinVarianteVendibleEsBorradorYNoEntraAlMenu() {
		Servicio lavado = new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG,
				5000, 0, false, true, true, 1,
				List.of(variante(11, 1, "Sin precio", 0, true),
						variante(12, 1, "Inactiva", 2000, false)));
		MenuBotones menu = new MenuBotones(List.of(lavado));

		assertThat(menu.servicio(1)).isNull();
		assertThat(menu.grupos()).isEmpty();
		assertThat(menu.servicios("lavado")).isEmpty();
	}

	@Test
	void gramaticaDeNivelDosYTresSegunTipoYVariantesActivas() {
		Servicio tenis = new Servicio(5, "TENIS", "Tenis", TipoCalculo.POR_PIEZA, 0, 0,
				false, false, true, 5,
				List.of(variante(17, 5, "Único", 10000, true),
						variante(18, 5, "Inactiva", 9000, false)));
		Servicio almohada = new Servicio(6, "ALMOHADA", "Almohada", TipoCalculo.POR_PIEZA,
				0, 0, false, false, true, 6,
				List.of(variante(19, 6, "Chica", 6000, true),
						variante(20, 6, "Grande", 8000, true),
						variante(21, 6, "Vieja", 5000, false)));
		Servicio costura = new Servicio(9, "COSTURA", "Costura", TipoCalculo.PRECIO_VARIABLE,
				0, 0, true, false, true, 9, List.of());
		Servicio planchado = new Servicio(7, "PLANCHADO", "Planchado",
				TipoCalculo.POR_PIEZA_GRANDE, 0, 0, false, false, true, 7,
				List.of(varianteTramo(22, 7, "Normal", 1),
						varianteTramo(23, 7, "Grande", 2)),
				List.of(new Tramo(1, 7, 1, 1, 1500, true, 1),
						new Tramo(2, 7, 2, 2, 3000, true, 2),
						new Tramo(3, 7, 3, 3, 4500, true, 3)));
		MenuBotones menu = new MenuBotones(List.of(tenis, almohada, costura, planchado));

		MenuBotones.ServicioMenu directo = menu.servicio(5);
		assertThat(directo.esDirecto()).isTrue();
		assertThat(directo.varianteId()).isEqualTo(17L);
		assertThat(directo.variantes()).isEmpty();

		MenuBotones.ServicioMenu variantes = menu.servicio(6);
		assertThat(variantes.esVariantes()).isTrue();
		assertThat(variantes.variantes())
			.extracting(MenuBotones.VarianteMenu::nombre)
			.containsExactly("Chica", "Grande");

		MenuBotones.ServicioMenu variable = menu.servicio(9);
		assertThat(variable.esVariable()).isTrue();
		assertThat(variable.varianteId()).isNull();
		assertThat(variable.variantes()).isEmpty();

		MenuBotones.ServicioMenu tramos = menu.servicio(7);
		assertThat(tramos.esVariantes()).isTrue();
		assertThat(tramos.variantes())
			.extracting(MenuBotones.VarianteMenu::nombre)
			.containsExactly("Normal", "Grande");
	}

	@Test
	void gruposEnOrdenFijoSinDomicilioNiBorradoresNiInactivos() {
		Servicio lavado = new Servicio(1, "LAVADO", "Lavado de ropa", TipoCalculo.POR_KG,
				5000, 0, false, true, true, 1,
				List.of(variante(11, 1, "Normal", 2000, true)));
		Servicio express = new Servicio(2, "EXPRESS", "Lavado express", TipoCalculo.POR_KG,
				5000, 0, false, false, true, 2,
				List.of(variante(12, 2, "Normal", 3000, true)));
		Servicio planchado = new Servicio(7, "PLANCHADO", "Planchado",
				TipoCalculo.POR_PIEZA_GRANDE, 0, 0, false, false, true, 7,
				List.of(varianteTramo(22, 7, "Normal", 1)),
				List.of(new Tramo(1, 7, 1, 1, 1500, true, 1)));
		Servicio secado = new Servicio(3, "SECADO", "Secado", TipoCalculo.POR_KG, 0, 7500,
				false, false, true, 3, List.of(variante(13, 3, "Normal", 1500, true)));
		Servicio costura = new Servicio(9, "COSTURA", "Costura", TipoCalculo.PRECIO_VARIABLE,
				0, 0, true, false, true, 9, List.of());
		Servicio gorra = new Servicio(30, "GORRA", "Gorra", TipoCalculo.POR_PIEZA, 0, 0,
				false, false, true, 30, List.of(variante(300, 30, "Único", 5000, true)));
		Servicio bufanda = new Servicio(31, "BUFANDA", "Bufanda", TipoCalculo.POR_PIEZA, 0, 0,
				false, false, true, 31, List.of());
		Servicio inactivo = new Servicio(32, "INACTIVO", "Servicio inactivo",
				TipoCalculo.POR_PIEZA, 0, 0, false, false, false, 32,
				List.of(variante(320, 32, "Único", 5000, true)));
		Servicio domicilio = new Servicio(10, "DOMICILIO", "Servicio a domicilio",
				TipoCalculo.DOMICILIO_KM, 0, 3000, false, false, true, 10, List.of());
		// Orden de catálogo desordenado a propósito: el menú ordena por `orden`.
		MenuBotones menu = new MenuBotones(
				List.of(gorra, costura, lavado, domicilio, planchado, bufanda, inactivo,
						express, secado));

		assertThat(menu.grupos())
			.extracting(MenuBotones.Grupo::clave)
			.containsExactly("lavado", "planchado", "secado", "costura", "otros");
		assertThat(menu.grupos())
			.extracting(MenuBotones.Grupo::nombre)
			.containsExactly("Lavado", "Planchado", "Secado", "Costura",
					"Otros servicios");
		assertThat(menu.servicios("lavado"))
			.extracting(MenuBotones.ServicioMenu::nombre)
			.containsExactly("Lavado de ropa", "Lavado express");
		assertThat(menu.servicios("otros"))
			.extracting(MenuBotones.ServicioMenu::nombre)
			.containsExactly("Gorra");

		assertThat(menu.servicio(10)).isNull();
		assertThat(menu.servicio(31)).isNull();
		assertThat(menu.servicio(32)).isNull();
		assertThat(menu.servicio(30)).isNotNull();

		MenuBotones.ServicioMenu secadoMenu = menu.servicio(3);
		assertThat(secadoMenu.ayuda())
			.isEqualTo("Peso ya seco; se cobra un mínimo de $75.00.");
		assertThat(secadoMenu.etiquetaPeso()).isEqualTo("Peso ya seco (kg)");
	}

	@Test
	void servicioDesconocidoYGrupoDesconocidoDevuelvenVacio() {
		MenuBotones menu = new MenuBotones(List.of());

		assertThat(menu.servicio(999)).isNull();
		assertThat(menu.servicios("no-existe")).isEmpty();
		assertThat(menu.grupos()).isEmpty();
	}

	// ------------------------------------------------------------- apoyo

	private static VarianteServicio variante(long id, long servicioId, String nombre,
			long precio, boolean activo) {
		return new VarianteServicio(id, servicioId, nombre, precio, null, false, false,
				activo);
	}

	private static VarianteServicio varianteTramo(long id, long servicioId, String nombre,
			int unidadesTramo) {
		return new VarianteServicio(id, servicioId, nombre, 0, null, unidadesTramo > 1, false,
				true, unidadesTramo);
	}

}
