package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.TramoService;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enlace web de la captura (reporte UX): pesos → centavos y kilos → gramos,
 * con el mismo criterio en todos los límites; nunca se redondea. La lectura
 * la hace {@code shared.web.Captura} y aquí se prueba qué mensaje pinta cada
 * campo y cómo se reexpresan en pesos los mensajes del dominio.
 */
class CapturaPesosTest {

	private final CapturaPesos captura = CapturaPesos.INSTANCIA;

	// ------------------------------------------------------------ precios

	@Test
	void veintePesosTresManerasSonLosMismosDosMilCentavos() {
		for (String texto : new String[] {"20", "20.00", "$20.00", " 20.00 "}) {
			assertThat(captura.aCentavosPrecio(texto, "variantePrecio", new LinkedHashMap<>()))
				.as(texto)
				.isEqualTo("2000");
		}
	}

	@Test
	void lasComasDeMilesNoCambianElValor() {
		assertThat(captura.aCentavosPrecio("1,234.56", "p", new LinkedHashMap<>()))
			.isEqualTo("123456");
		assertThat(captura.aCentavosPrecio("$1,000.00", "p", new LinkedHashMap<>()))
			.isEqualTo("100000");
	}

	@Test
	void limitesDelMonto() {
		// Límite inferior: cero exacto.
		assertThat(captura.aCentavosPrecio("0", "p", new LinkedHashMap<>())).isEqualTo("0");
		assertThat(captura.aCentavosPrecio("0.00", "p", new LinkedHashMap<>())).isEqualTo("0");
		// Un centavo es la unidad mínima.
		assertThat(captura.aCentavosPrecio("0.01", "p", new LinkedHashMap<>())).isEqualTo("1");
		// Negativo: pasa tal cual para que el servicio diga que no puede ser
		// menor que cero (la regla sigue siendo del dominio).
		assertThat(captura.aCentavosPrecio("-5", "p", new LinkedHashMap<>())).isEqualTo("-500");
	}

	@Test
	void unPrecioConMasDeDosDecimalesSeRechazaSinRedondear() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aCentavosPrecio("20.005", "variantePrecio", errores)).isNull();

		assertThat(errores).containsEntry("variantePrecio", CapturaPesos.MONTO_INVALIDO);
		assertThat(CapturaPesos.MONTO_INVALIDO)
			.isEqualTo("Escriba el precio con máximo 2 decimales. Ejemplo: 20.00");
	}

	@Test
	void unPrecioSinNumeroSeRechazaConElMismoMensaje() {
		for (String texto : new String[] {"abc", "20,00", "1e2", "$", ".5", "20."}) {
			Map<String, String> errores = new LinkedHashMap<>();

			assertThat(captura.aCentavosPrecio(texto, "montoMinimo", errores)).as(texto).isNull();

			assertThat(errores).containsEntry("montoMinimo", CapturaPesos.MONTO_INVALIDO);
		}
	}

	// --------------------------------------------------- montos neutros (L4)

	@Test
	void unMontoQueNoEsPrecioUsaElMensajeNeutro() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aCentavosMonto("veinte", "varianteComision", errores)).isNull();

		assertThat(errores).containsEntry("varianteComision",
				CapturaPesos.MONTO_INVALIDO_NEUTRO);
		assertThat(CapturaPesos.MONTO_INVALIDO_NEUTRO)
			.isEqualTo("Escriba el monto con máximo 2 decimales. Ejemplo: 20.00");
	}

	@Test
	void elMontoNeutroLeeElMismoFormatoQueElPrecio() {
		for (String texto : new String[] {"75", "75.00", "$75.00", "1,050.50"}) {
			assertThat(captura.aCentavosMonto(texto, "minimoCentavos", new LinkedHashMap<>()))
				.as(texto)
				.isEqualTo(texto.startsWith("1,") ? "105050" : "7500");
		}
	}

	@Test
	void unMontoSinDatoPasaVacioParaQueElServicioDigaQueEsObligatorio() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aCentavosPrecio(null, "p", errores)).isEmpty();
		assertThat(captura.aCentavosPrecio("", "p", errores)).isEmpty();
		assertThat(captura.aCentavosMonto("   ", "p", errores)).isEmpty();

		assertThat(errores).isEmpty();
	}

	@Test
	void unMontoQueDesbordaSeRechazaSinDecirLaUnidadInterna() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aCentavosPrecio("9,999,999,999,999,999,999", "p", errores)).isNull();

		assertThat(errores).containsEntry("p", CapturaPesos.MONTO_FUERA_DE_RANGO);
		assertThat(CapturaPesos.MONTO_FUERA_DE_RANGO).isEqualTo("Escriba un monto menor.");
		assertThat(CapturaPesos.MONTO_FUERA_DE_RANGO).doesNotContain("centavos");
	}

	// -------------------------------------------------------------- kilos

	@Test
	void kilosValidosSeConviertenAGramos() {
		assertThat(captura.aGramos("5", "pesoMinimo", new LinkedHashMap<>()))
			.isEqualTo("5000");
		assertThat(captura.aGramos("4.750", "pesoMinimo", new LinkedHashMap<>()))
			.isEqualTo("4750");
		assertThat(captura.aGramos("0", "pesoMinimo", new LinkedHashMap<>()))
			.isEqualTo("0");
		assertThat(captura.aGramos("-5", "pesoMinimo", new LinkedHashMap<>()))
			.isEqualTo("-5000");
	}

	@Test
	void kilosConMasDeTresDecimalesSeRechazanSinRedondear() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aGramos("4.7505", "minimoGramos", errores)).isNull();

		assertThat(errores).containsEntry("minimoGramos", CapturaPesos.KILOS_INVALIDOS);
		assertThat(CapturaPesos.KILOS_INVALIDOS)
			.isEqualTo("Escriba los kilos con máximo 3 decimales. Ejemplo: 5 o 4.750");
	}

	@Test
	void kilosSinNumeroSeRechazan() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aGramos("cinco", "minimoGramos", errores)).isNull();

		assertThat(errores).containsEntry("minimoGramos", CapturaPesos.KILOS_INVALIDOS);
	}

	@Test
	void kilosSinDatoPasaVacioParaQueElServicioDigaQueEsObligatorio() {
		Map<String, String> errores = new LinkedHashMap<>();

		assertThat(captura.aGramos(null, "p", errores)).isEmpty();
		assertThat(captura.aGramos("  ", "p", errores)).isEmpty();

		assertThat(errores).isEmpty();
	}

	// --------------------------------------------------- texto para pintar

	@Test
	void losEnterosDelDominioSePintanComoLosCapturaElAdministrador() {
		assertThat(captura.monto(1500)).isEqualTo("15.00");
		assertThat(captura.monto(0)).isEqualTo("0.00");
		assertThat(captura.monto(5)).isEqualTo("0.05");
		assertThat(captura.monto(100000)).isEqualTo("1000.00");
		assertThat(captura.monto(-550)).isEqualTo("-5.50");

		assertThat(captura.kilos(5000)).isEqualTo("5");
		assertThat(captura.kilos(4750)).isEqualTo("4.750");
		assertThat(captura.kilos(0)).isEqualTo("0");
		assertThat(captura.kilos(6200)).isEqualTo("6.200");
		assertThat(captura.kilos(-4750)).isEqualTo("-4.750");
	}

	@Test
	void loQueSePintaVuelveAEntrarSinCambiar() {
		// Round trip: pintar y volver a capturar no mueve el valor.
		for (long centavos : new long[] {0, 1, 1500, 2000, 100000, -550}) {
			assertThat(captura.aCentavosPrecio(captura.monto(centavos), "p",
					new LinkedHashMap<>()))
				.as(String.valueOf(centavos))
				.isEqualTo(String.valueOf(centavos));
		}
		for (long gramos : new long[] {0, 1, 4750, 5000, 6200, -4750}) {
			assertThat(captura.aGramos(captura.kilos(gramos), "p", new LinkedHashMap<>()))
				.as(String.valueOf(gramos))
				.isEqualTo(String.valueOf(gramos));
		}
	}

	// ------------------------------------------- mensajes del dominio (L1/L2)

	@Test
	void elRangoDelPrecioDelServicioSeDiceEntreLasDosCotasEnPesos() {
		// La frase sale del dominio: una sola vez y con su tope.
		assertThat(CatalogoService.RANGO_PRECIO)
			.isEqualTo("El precio debe estar entre 0 y 100000 centavos.");

		assertThat(captura.enPesos(Map.of("variantePrecio", CatalogoService.RANGO_PRECIO)))
			.containsExactly(Map.entry("variantePrecio",
					"El precio debe estar entre $0.00 y $1,000.00."));
	}

	@Test
	void elRangoDeLaComisionDelServicioSeDiceEntreLasDosCotasEnPesos() {
		assertThat(CatalogoService.RANGO_COMISION)
			.isEqualTo("La comisión debe estar entre 0 y 100000 centavos.");

		assertThat(captura.enPesos(Map.of("varianteComision", CatalogoService.RANGO_COMISION)))
			.containsExactly(Map.entry("varianteComision",
					"La comisión debe estar entre $0.00 y $1,000.00."));
	}

	@Test
	void laTablaDeTramosIncompletaSeDiceCompletaYSinUnidades() {
		// La frase vive en el dominio: no se copia aquí.
		assertThat(captura.enPesos(Map.of("tramos", TramoService.TABLA_INCOMPLETA)))
			.containsExactly(Map.entry("tramos",
					"Complete los 12 precios. Cada uno debe ser mayor que cero."));
	}

	@Test
	void losMensajesSinUnidadesNoSeTocan() {
		Map<String, String> errores = new LinkedHashMap<>();
		errores.put("nombre", "Este campo es obligatorio.");
		errores.put("varianteComision", "La comisión no puede superar el precio.");
		errores.put("precios[3]", "El precio debe ser mayor que cero.");
		errores.put("minimoCentavos", "Debe ser mayor o igual a 0.");

		assertThat(captura.enPesos(errores)).isEqualTo(errores);
		assertThat(captura.enPesos(errores).values()).noneMatch(m -> m.contains("centavos"));
	}

	@Test
	void sinErroresNoSeConvierteNada() {
		Map<String, String> vacio = new LinkedHashMap<>();

		assertThat(captura.enPesos(vacio)).isSameAs(vacio);
	}

}
