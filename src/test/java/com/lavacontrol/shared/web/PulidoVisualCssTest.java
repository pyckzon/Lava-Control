package com.lavacontrol.shared.web;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pulido visual Fase 1.1 sobre la hoja servida: los pares de color y tamaños
 * que la auditoría UX ya verificó (AA, 44 px táctiles, radios) quedan
 * fijados aquí para que una regresión de CSS los rompa en la prueba, no en
 * la pantalla. Se lee del classpath, el mismo recurso que entrega el jar.
 */
class PulidoVisualCssTest {

	private static String css;

	@BeforeAll
	static void cargarCss() throws IOException {
		try (InputStream entrada = PulidoVisualCssTest.class
				.getResourceAsStream("/static/css/lava.css")) {
			assertThat(entrada).as("la hoja lava.css está en el classpath").isNotNull();
			css = new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	/** Cuerpos de las reglas cuyo selector contiene el texto dado. */
	private static List<String> cuerposDe(String selector) {
		List<String> cuerpos = new ArrayList<>();
		Matcher reglas = Pattern.compile("([^{}]+)\\{([^{}]*)\\}").matcher(css);
		while (reglas.find()) {
			if (reglas.group(1).contains(selector)) {
				cuerpos.add(reglas.group(2));
			}
		}
		return cuerpos;
	}

	@Test
	void elResumenDeErroresUsaColoresDeErrorYNuncaElFondoDeExito() {
		List<String> cuerpos = cuerposDe(".resumen-error");
		assertThat(cuerpos).isNotEmpty();
		assertThat(cuerpos).anySatisfy(cuerpo -> assertThat(cuerpo)
			.contains("var(--error-fondo)", "var(--error-borde)", "var(--error-texto)"));
		assertThat(cuerpos).noneSatisfy(cuerpo -> assertThat(cuerpo)
			.contains("var(--exito-fondo)"));
	}

	@Test
	void losInputsYAccionesDeLaNotaMidenAlMenos44px() {
		assertThat(cuerposDe(".tabla-nota input"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("min-height: 44px"));
		assertThat(cuerposDe(".tabla-nota .acciones button"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("min-width: 44px"));
	}

	@Test
	void cadaEstadoDeOrdenTieneSuTokenDeColorExacto() {
		assertThat(css).contains(
				"--estado-recibida-fondo: #dbeafe", "--estado-recibida-texto: #1e40af",
				"--estado-proceso-fondo: #fdf1d8", "--estado-proceso-texto: #7a5200",
				"--estado-lista-fondo: #e3f5e9", "--estado-lista-texto: #146c2e",
				"--estado-entregada-fondo: #ecfdf5",
				"--estado-entregada-texto: #065f46",
				"--estado-cancelada-fondo: #ececec",
				"--estado-cancelada-texto: #555555");
		for (String estado : List.of("recibida", "en-proceso", "lista", "entregada",
				"cancelada")) {
			assertThat(cuerposDe(".insignia-" + estado)).as("insignia %s", estado)
				.isNotEmpty();
		}
	}

	@Test
	void laNotaEsFielALaFisicaFolioRojoEncabezadoAzulYTotalGrande() {
		assertThat(cuerposDe(".folio-nota"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("var(--acento-nota)"));
		assertThat(cuerposDe(".tabla-nota thead th"))
			.anySatisfy(cuerpo -> assertThat(cuerpo)
				.contains("background: var(--tabla-head)"));
		assertThat(cuerposDe(".total-caja span"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("font-size: 1.6rem"));
		assertThat(cuerposDe(".tabla th"))
			.anySatisfy(cuerpo -> assertThat(cuerpo)
				.contains("background: var(--tabla-head-suave)"));
	}

	@Test
	void sinSolidoExtraElNivelGrandeExpandidoNoUsaFondoPrimario() {
		assertThat(cuerposDe(".boton-grande"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("min-height: 72px"));
		assertThat(cuerposDe(".boton-agregar"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("min-height: 56px",
					"min-width: 56px"));
		// M1: expandido con fondo suave y texto/borde fuerte, nunca el
		// fondo primario sólido de «Guardar orden».
		assertThat(cuerposDe(".boton-grande.activo"))
			.as("el estado expandido existe")
			.anySatisfy(cuerpo -> assertThat(cuerpo)
				.contains("background: var(--tabla-head-suave)",
						"color: var(--tabla-head)", "border-color: var(--tabla-head)"));
		assertThat(cuerposDe(".boton-grande.activo"))
			.noneSatisfy(cuerpo -> assertThat(cuerpo)
				.contains("background: var(--primario)"));
		assertThat(cuerposDe("[aria-expanded=\"true\"]"))
			.noneSatisfy(cuerpo -> assertThat(cuerpo)
				.contains("background: var(--primario)"));
	}

	@Test
	void laMarcaEnFilaSoloEnElHeaderYApiladaEnAcceso() {
		assertThat(css).contains("header .marca {");
		assertThat(css).doesNotContain("\n.marca {");
		// Header: nombre y lema en fila; acceso (login/setup): apilados.
		assertThat(cuerposDe("header .marca"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("flex-direction: row"));
		assertThat(cuerposDe(".tarjeta-acceso .marca"))
			.anySatisfy(cuerpo -> assertThat(cuerpo)
				.contains("display: flex", "flex-direction: column"));
	}

	@Test
	void escalaTipograficaYRadiosDeLaAuditoria() {
		assertThat(css).contains("--texto-titulo: 1.75rem", "--texto-subtitulo: 1.25rem",
				"--radio-control: 6px", "--radio-tarjeta: 8px",
				"--radio-insignia: 999px", "--borde: #6b7280",
				"--acento-nota: #b91c1c", "--tabla-head: #1e40af",
				"--tabla-head-suave: #dbeafe", "--tabla-head-suave-texto: #1e3a8a",
				"--error-texto: #991b1b", "--error-fondo: #fef2f2");
	}

	@Test
	void loAngostoDesbordaConScrollNoSeRompe() {
		assertThat(cuerposDe(".tabla-scroll"))
			.anySatisfy(cuerpo -> assertThat(cuerpo).contains("overflow-x: auto"));
		int media = css.indexOf("@media (max-width: 900px)");
		assertThat(media).as("existe el corte responsive de la barra").isNotNegative();
		assertThat(css.substring(media)).contains("overflow-x: auto");
	}
}
