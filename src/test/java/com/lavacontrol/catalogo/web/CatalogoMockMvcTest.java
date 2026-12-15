package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.AltaServicio;
import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.Tramo;
import com.lavacontrol.catalogo.TramoService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * MockMvc del catálogo (spec §5.4, §12 y §16.3, reporte UX): solo el
 * administrador entra, el operador y soporte reciben 403, el POST exige CSRF
 * en cada ruta de escritura, un alta inválida repinta con errores (conservando
 * lo capturado), un borrador no se activa (422), un id inexistente responde
 * 404 y el enlace del menú solo aparece para el administrador.
 *
 * <p>La captura es en <strong>pesos y kilos</strong> (ADR-055): las pruebas
 * envían 20.00 y leen 2000 centavos en la base, rechazan 20.005 sin guardar y
 * comprueban que la página no muestra las palabras internas.</p>
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CatalogoMockMvcTest {

	private static final String CLAVE = "clave-segura-12";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private WebApplicationContext contexto;

	@Autowired
	private UsuarioService usuariosServicio;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private CatalogoService catalogo;

	@Autowired
	private TramoService tramosServicio;

	@Autowired
	private JdbcClient jdbc;

	private MockMvc mockMvc;

	@BeforeEach
	void preparar() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		if (usuarios.contarTodos() == 0) {
			long adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR,
					adminId);
			usuariosServicio.crear("soporte.uno", CLAVE, CLAVE, "Beto", Rol.SOPORTE, adminId);
		}
	}

	// --------------------------------------------------------- matriz de roles

	@Test
	@Order(1)
	void elOperadorYElSoporteNoPuedenVerElCatalogo() throws Exception {
		mockMvc.perform(get("/catalogo").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
		mockMvc.perform(get("/catalogo").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(2)
	void anonimoEsRedirigidoAlAcceso() throws Exception {
		mockMvc.perform(get("/catalogo"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/login*"));
	}

	@Test
	@Order(3)
	void elAdministradorVeElCatalogoConElFormularioYLosTipos() throws Exception {
		mockMvc.perform(get("/catalogo").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attributeExists("servicios", "tipos", "form", "errores",
					"ayudas", "captura"))
			.andExpect(content().string(containsString("de servicios y precios")));
	}

	@Test
	@Order(4)
	void elEnlaceDelCatalogoDelMenuSoloApareceParaElAdministrador() throws Exception {
		mockMvc.perform(get("/").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("href=\"/catalogo\"")));

		mockMvc.perform(get("/").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("href=\"/catalogo\""))));
	}

	// -------------------------------------------------------------- escritura

	@Test
	@Order(5)
	void elAdministradorCreaUnServicioVendible() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("nombre", "Mantas de algodón")
			.param("tipo", "POR_PIEZA")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "0")
			.param("varianteNombre", "Individual")
			.param("variantePrecio", "140.00")
			.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=servicio&objeto=*"));

		Servicio creado = catalogo.todos().stream()
			.filter(s -> s.nombre().equals("Mantas de algodón"))
			.findFirst()
			.orElseThrow();
		assertThat(creado.estado()).isEqualTo("Activo");
		assertThat(creado.variantes()).hasSize(1);
		assertThat(creado.variantes().get(0).precioCentavos()).isEqualTo(14000);
	}

	@Test
	@Order(6)
	void unAltaInvalidaRepintaElFormularioConElErrorDelCampo() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("nombre", "  ")
			.param("tipo", "POR_KG")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "0"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("nombre")));
	}

	@Test
	@Order(7)
	void unTipoNoDisponibleSeRechazaConSuMotivo() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("nombre", "Artículo suelto")
			.param("tipo", "POR_ARTICULO")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "0"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("tipo")));
	}

	@Test
	@Order(8)
	void activarUnBorradorResponde422ConElMotivoYElNombreDelServicio() throws Exception {
		long id = catalogo.crear(new AltaServicio("Bordado", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());

		mockMvc.perform(post("/catalogo/" + id + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("catalogo"))
			// Sin campo que marcar en esta pantalla: el motivo se pinta como
			// aviso de error con el nombre del servicio y sin el resumen
			// genérico de «campos marcados» (revisión L6).
			.andExpect(model().attribute("error",
					"No se puede activar \"Bordado\": agregue un precio antes."))
			.andExpect(content().string(containsString(
					"No se puede activar &quot;Bordado&quot;: agregue un precio antes.")))
			.andExpect(content().string(not(containsString("Corrija los campos marcados"))));
	}

	@Test
	@Order(9)
	void desactivarUnServicioRedirigeConAviso() throws Exception {
		Servicio tenis = catalogo.todos().stream()
			.filter(s -> s.codigo().equals("TENIS"))
			.findFirst()
			.orElseThrow();

		mockMvc.perform(post("/catalogo/" + tenis.id() + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=estado&objeto=*"));

		assertThat(catalogo.porId(tenis.id()).orElseThrow().activo()).isFalse();
	}

	@Test
	@Order(10)
	void elOperadorNoPuedeEscribirEnElCatalogo() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("nombre", "Intruso")
			.param("tipo", "POR_KG")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "0"))
			.andExpect(status().isForbidden());

		assertThat(catalogo.todos()).extracting(Servicio::nombre).doesNotContain("Intruso");
	}

	@Test
	@Order(11)
	void elPostSinCsrfResponde403() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
			.param("nombre", "Sin token")
			.param("tipo", "POR_KG")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "0"))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(12)
	void editarUnServicioCambiaNombreYMinimosSinTocarElCodigo() throws Exception {
		long id = catalogo.crear(new AltaServicio("Paraguas", "POR_PIEZA", "0", "0",
				"Único", "9000", ""), usuarios.porUsername("duenio").orElseThrow());

		mockMvc.perform(post("/catalogo/" + id).with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("nombre", "Paraguas plegable")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "120.00"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=editado&objeto=*"));

		Servicio editado = catalogo.porId(id).orElseThrow();
		assertThat(editado.nombre()).isEqualTo("Paraguas plegable");
		assertThat(editado.codigo()).isEqualTo("PARAGUAS");
		assertThat(editado.minimoCentavos()).isEqualTo(12000);
	}

	@Test
	@Order(13)
	void editarUnServicioConNombreVacioRepintaConElError() throws Exception {
		long id = catalogo.crear(new AltaServicio("Cobija", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());

		String html = mockMvc.perform(post("/catalogo/" + id)
				.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("nombre", "  ")
			.param("pesoMinimo", "0")
			.param("montoMinimo", "0"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("nombre")))
			.andExpect(model().attribute("edicion", hasProperty("servicioId", is(id))))
			.andExpect(model().attribute("edicion", hasProperty("nombre", is("  "))))
			.andExpect(model().attribute("edicionTitulo",
					is("Revisa el servicio \"Cobija\"")))
			.andExpect(model().attribute("form", hasProperty("nombre", nullValue())))
			.andReturn().getResponse().getContentAsString();

		String tarjeta = tarjetaCorregir(html);
		assertThat(tarjeta).contains("action=\"/catalogo/" + id + "\"",
				"id=\"corregir-nombre\"");
		assertThat(tarjeta).doesNotContain("id=\"corregir-variante-nombre\"");
	}

	@Test
	@Order(14)
	void agregarUnaVarianteDesdeLaPantallaVuelveVendibleElServicio() throws Exception {
		long id = catalogo.crear(new AltaServicio("Cortinas", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());

		mockMvc.perform(post("/catalogo/" + id + "/variantes")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("varianteNombre", "Chica")
				.param("variantePrecio", "80.00")
				.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=variante&objeto=*"));

		assertThat(catalogo.porId(id).orElseThrow().estado()).isEqualTo("Activo");
		assertThat(catalogo.porId(id).orElseThrow().variantes().get(0).precioCentavos())
			.isEqualTo(8000);
	}

	@Test
	@Order(15)
	void unaVarianteRepetidaRepintaConElConflictoDelNombre() throws Exception {
		long id = catalogo.crear(new AltaServicio("Alfombras", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());
		catalogo.agregarVariante(id, "Grande", "20000", "",
				usuarios.porUsername("duenio").orElseThrow());

		String html = mockMvc.perform(post("/catalogo/" + id + "/variantes")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("varianteNombre", "Grande")
				.param("variantePrecio", "250.00"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("varianteNombre")))
			.andExpect(model().attribute("edicion", hasProperty("servicioId", is(id))))
			.andExpect(model().attribute("edicion",
					hasProperty("varianteNombre", is("Grande"))))
			.andExpect(model().attribute("edicion", hasProperty("varianteNueva", is(true))))
			.andExpect(model().attribute("edicion", hasProperty("varianteId", nullValue())))
			.andExpect(model().attribute("form", hasProperty("varianteNombre", nullValue())))
			.andReturn().getResponse().getContentAsString();

		// El HTML importa: es lo que ve el administrador. Sin la marca de
		// "variante nueva" la tarjeta apuntaría a la edición del servicio y un
		// segundo clic cambiaría su nombre en vez de crear la variante.
		String tarjeta = tarjetaCorregir(html);
		assertThat(tarjeta).contains("action=\"/catalogo/" + id + "/variantes\"",
				"id=\"corregir-variante-nombre\"", "Ya existe una variante con ese nombre");
		assertThat(tarjeta).doesNotContain("id=\"corregir-nombre\"");
	}

	@Test
	@Order(16)
	void editarActivarYDesactivarUnaVarianteDesdeLaPantalla() throws Exception {
		long servicioId = catalogo.crear(new AltaServicio("Zapatos", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());
		long varianteId = catalogo.agregarVariante(servicioId, "Par", "15000", "",
				usuarios.porUsername("duenio").orElseThrow());

		mockMvc.perform(precioDeVariante(varianteId, "Par", "160.00", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=variante&objeto=*"));
		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(16000));

		mockMvc.perform(post("/catalogo/variantes/" + varianteId + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=estado&objeto=*"));
		assertThat(catalogo.porId(servicioId).orElseThrow().vendible()).isFalse();

		mockMvc.perform(post("/catalogo/variantes/" + varianteId + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=estado&objeto=*"));
		assertThat(catalogo.porId(servicioId).orElseThrow().vendible()).isTrue();
	}

	@Test
	@Order(17)
	void activarUnServicioInactivoConPrecioRedirigeConAviso() throws Exception {
		long id = catalogo.crear(new AltaServicio("Bolsas", "POR_PIEZA", "0", "0",
				"Único", "3000", ""), usuarios.porUsername("duenio").orElseThrow());
		catalogo.desactivar(id, usuarios.porUsername("duenio").orElseThrow());

		mockMvc.perform(post("/catalogo/" + id + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=estado&objeto=*"));

		assertThat(catalogo.porId(id).orElseThrow().vendible()).isTrue();
	}

	// -------------------------------------------------- errores por ruta

	@Test
	@Order(18)
	void elGetDeUnaRutaQueSoloTienePostResponde405() throws Exception {
		// GET /catalogo/999999 no llega a ErroresWeb: la ruta /catalogo/{id}
		// solo tiene manejador POST, así que Spring responde 405 Method Not
		// Allowed (la URL existe, el método no). No se le agrega un GET solo
		// para forzar el 404: se comprueba el comportamiento real.
		mockMvc.perform(get("/catalogo/999999")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isMethodNotAllowed());
	}

	@Test
	@Order(19)
	void lasRutasDeEscrituraDelCatalogoConIdInexistenteResponden404() throws Exception {
		// Llegan al servicio y terminan en NoEncontradoException → 404
		// (shared/web/ErroresWeb.java).
		mockMvc.perform(post("/catalogo/999999").with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Nada")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "0"))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/999999/activar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/variantes/999999")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf())
				.param("varianteNombre", "Único")
				.param("variantePrecio", "10.00"))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/variantes/999999/activar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/variantes/999999/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/999999/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/999999/variantes")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf())
				.param("varianteNombre", "Único")
				.param("variantePrecio", "10.00"))
			.andExpect(status().isNotFound());
	}

	@Test
	@Order(20)
	void cadaRutaDeEscrituraDelCatalogoRechazaElPostSinCsrf() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Espejos de pared", "POR_PIEZA", "0",
				"0", "", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "7000", "", admin);

		mockMvc.perform(post("/catalogo/" + servicioId + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/" + servicioId + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/" + servicioId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("nombre", "Sin token")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "0"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/" + servicioId + "/variantes")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("varianteNombre", "Chico")
				.param("variantePrecio", "50.00"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/variantes/" + varianteId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("varianteNombre", "Único")
				.param("variantePrecio", "80.00"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/variantes/" + varianteId + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/variantes/" + varianteId + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());

		// Nada de lo anterior pasó: el servicio sigue como estaba.
		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(7000));
	}

	@Test
	@Order(21)
	void editarUnaVarianteConPrecioInvalidoRepintaConLoCapturado() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Cojines", "POR_PIEZA", "0", "0", "",
				"", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Chico", "6000", "", admin);

		String html = mockMvc.perform(precioDeVariante(varianteId, "Chico", "no-es-numero",
				"5.00"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("variantePrecio")))
			.andExpect(model().attribute("edicion", hasProperty("varianteId", is(varianteId))))
			.andExpect(model().attribute("edicion",
					hasProperty("variantePrecio", is("no-es-numero"))))
			.andExpect(model().attribute("edicion",
					hasProperty("varianteComision", is("5.00"))))
			.andExpect(model().attribute("edicion", hasProperty("varianteNueva", is(false))))
			.andExpect(model().attribute("form", hasProperty("variantePrecio", nullValue())))
			.andReturn().getResponse().getContentAsString();

		String tarjeta = tarjetaCorregir(html);
		assertThat(tarjeta).contains("action=\"/catalogo/variantes/" + varianteId + "\"",
				"id=\"corregir-variante-precio\"", "value=\"no-es-numero\"",
				"aria-describedby=\"corregir-variante-precio-error\"");
		assertThat(tarjeta).doesNotContain("id=\"corregir-nombre\"");

		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(6000));
	}

	@Test
	@Order(22)
	void unaVarianteNuevaConPrecioInvalidoCorrigeSobreElAlta() throws Exception {
		long id = catalogo.crear(new AltaServicio("Batas", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());

		String html = mockMvc.perform(post("/catalogo/" + id + "/variantes")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("varianteNombre", "Larga")
				.param("variantePrecio", "abc")
				.param("varianteComision", ""))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("variantePrecio")))
			.andExpect(model().attribute("edicion", hasProperty("servicioId", is(id))))
			.andExpect(model().attribute("edicion", hasProperty("varianteId", nullValue())))
			.andExpect(model().attribute("edicion", hasProperty("varianteNueva", is(true))))
			.andReturn().getResponse().getContentAsString();

		String tarjeta = tarjetaCorregir(html);
		assertThat(tarjeta).contains("action=\"/catalogo/" + id + "/variantes\"",
				"id=\"corregir-variante-precio\"", "value=\"abc\"");
		assertThat(tarjeta).doesNotContain("id=\"corregir-nombre\"");
		assertThat(catalogo.porId(id).orElseThrow().variantes()).isEmpty();
	}

	// ------------------------------------------------ tramos (ADR-049)

	@Test
	@Order(23)
	void laPantallaMuestraLaTablaDeTramosDelPlanchado() throws Exception {
		long id = planchadoId();

		mockMvc.perform(get("/catalogo").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Tramos por cantidad")))
			.andExpect(content().string(containsString(
					"action=\"/catalogo/" + id + "/tramos\"")))
			.andExpect(content().string(containsString("name=\"precios[11]\"")));
	}

	@Test
	@Order(24)
	void elAdministradorGuardaLaTablaDeTramos() throws Exception {
		long id = planchadoId();
		List<String> precios = preciosV7();
		precios.set(0, "16.00");

		mockMvc.perform(postTramos(id, "ADMINISTRADOR", precios))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=tramos&objeto=*"));

		assertThat(catalogo.porId(id).orElseThrow().tramos())
			.filteredOn(t -> t.desde() == 1)
			.singleElement()
			.satisfies(t -> assertThat(t.precioTotalCentavos()).isEqualTo(1600));

		// Se restituye la tabla de la spec para no alterar el resto de pruebas
		// (el servicio trabaja en enteros, no en la captura).
		precios.set(0, "15.00");
		tramosServicio.guardar(id, preciosV7Centavos(),
				usuarios.porUsername("duenio").orElseThrow());
	}

	@Test
	@Order(25)
	void unaTablaDeTramosIncompletaRepintaConElErrorYLoCapturado() throws Exception {
		long id = planchadoId();
		List<String> once = new ArrayList<>(preciosV7());
		once.set(2, "19.99");
		once.remove(11);

		mockMvc.perform(postTramos(id, "ADMINISTRADOR", once))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores",
					hasEntry("tramos", "Complete los 12 precios. Cada uno debe ser "
							+ "mayor que cero.")))
			.andExpect(content().string(containsString("value=\"19.99\"")))
			// El error de la tabla tiene id propio por servicio y los campos
			// de la tabla lo referencian (revisión L7).
			.andExpect(content().string(containsString("id=\"tramos-error-" + id + "\"")))
			.andExpect(content().string(containsString(
					"aria-describedby=\"tramos-error-" + id + "\"")))
			.andExpect(content().string(not(containsString("id=\"tramos-error\""))));
	}

	@Test
	@Order(26)
	void unPrecioDeTramoInvalidoRepintaLaFilaConSuError() throws Exception {
		long id = planchadoId();
		List<String> precios = preciosV7();
		precios.set(3, "0");

		mockMvc.perform(postTramos(id, "ADMINISTRADOR", precios))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("precios[3]")))
			.andExpect(content().string(containsString("El precio debe ser mayor que cero.")));

		// Nada se escribió: el tramo 4 sigue como lo dejó V7.
		assertThat(catalogo.porId(id).orElseThrow().tramos())
			.extracting(Tramo::precioTotalCentavos)
			.contains(6000L);
	}

	@Test
	@Order(27)
	void elOperadorYElSoporteNoPuedenGuardarTramos() throws Exception {
		long id = planchadoId();

		mockMvc.perform(postTramos(id, "OPERADOR", preciosV7()))
			.andExpect(status().isForbidden());
		mockMvc.perform(postTramos(id, "SOPORTE", preciosV7()))
			.andExpect(status().isForbidden());

		assertThat(catalogo.porId(id).orElseThrow().tramos())
			.extracting(Tramo::precioTotalCentavos)
			.contains(4500L);
	}

	@Test
	@Order(28)
	void guardarTramosSinCsrfResponde403() throws Exception {
		long id = planchadoId();
		MockHttpServletRequestBuilder peticion = post("/catalogo/" + id + "/tramos")
			.with(user("duenio").roles("ADMINISTRADOR"));
		for (int i = 0; i < 12; i++) {
			peticion.param("precios[" + i + "]", "15.00");
		}

		mockMvc.perform(peticion).andExpect(status().isForbidden());
	}

	@Test
	@Order(29)
	void guardarTramosDeUnServicioInexistenteResponde404() throws Exception {
		mockMvc.perform(postTramos(999999, "ADMINISTRADOR", preciosV7()))
			.andExpect(status().isNotFound());
	}

	@Test
	@Order(30)
	void laTablaDeTramosMuestraDoceFilasAunqueFalteUnaYMarcaLasInactivas() throws Exception {
		long id = planchadoId();
		// Base tocada a mano: falta el tramo de 5 y el de 6 está de baja. La
		// pantalla debe seguir mostrando 12 filas, con el hueco vacío y el
		// inactivo sin precio capturado, para poder reparar la tabla.
		jdbc.sql("DELETE FROM servicio_tramo WHERE servicio_id = :servicio AND desde = 5")
			.param("servicio", id)
			.update();
		jdbc.sql("""
				UPDATE servicio_tramo SET activo = 0
				WHERE servicio_id = :servicio AND desde = 6
				""")
			.param("servicio", id)
			.update();
		try {
			String html = mockMvc.perform(get("/catalogo")
					.with(user("duenio").roles("ADMINISTRADOR")))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

			String tarjeta = seccionTramos(html);
			assertThat(contar(tarjeta, "name=\"precios[")).isEqualTo(12);
			// Sin columna «Vigente»: la tabla solo dice unidades y precio.
			assertThat(tarjeta).doesNotContain("Vigente");

			int hueco = tarjeta.indexOf("name=\"precios[4]\"");
			assertThat(hueco).as("la fila hueca debe seguir en el formulario").isNotNegative();
			assertThat(tarjeta.substring(hueco, hueco + 220)).contains("value=\"\"");
		}
		finally {
			// Se restituye la tabla de la spec (inserta el 5 y reactiva el 6).
			tramosServicio.guardar(id, preciosV7Centavos(),
					usuarios.porUsername("duenio").orElseThrow());
		}
	}

	// ------------------------------------------- captura en pesos (reporte UX)

	@Test
	@Order(31)
	void losMontosSeCapturanEnPesosYSeGuardanComoCentavos() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Pesos", "POR_PIEZA", "0", "0",
				"", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "1000", "", admin);

		// 20, 20.00 y $20.00 son los mismos 2000 centavos.
		for (String capturado : List.of("20", "20.00", "$20.00")) {
			mockMvc.perform(precioDeVariante(varianteId, "Único", capturado, ""))
				.andExpect(status().is3xxRedirection());

			assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
				.singleElement()
				.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(2000));
		}

		// Comas de miles: $1,000.00 es justo el tope que el servicio acepta.
		mockMvc.perform(precioDeVariante(varianteId, "Único", "$1,000.00", ""))
			.andExpect(status().is3xxRedirection());

		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(100000));
	}

	@Test
	@Order(32)
	void unMontoConMasDeDosDecimalesSeRechazaJuntoAlCampoSinGuardar() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Decimales", "POR_PIEZA", "0", "0",
				"", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "6000", "", admin);

		// Más de 2 decimales: sin redondear y sin guardar.
		String html = mockMvc.perform(precioDeVariante(varianteId, "Único", "20.005", ""))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("variantePrecio", CapturaPesos.MONTO_INVALIDO)))
			.andReturn().getResponse().getContentAsString();

		assertThat(tarjetaCorregir(html)).contains("value=\"20.005\"",
				"aria-describedby=\"corregir-variante-precio-error\"");
		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(6000));

		// Texto sin número: el mismo mensaje junto al campo.
		mockMvc.perform(precioDeVariante(varianteId, "Único", "veinte pesos", ""))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("variantePrecio", CapturaPesos.MONTO_INVALIDO)));

		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(6000));
	}

	@Test
	@Order(33)
	void losKilosAdmitenMaximoTresDecimalesExactos() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long id = catalogo.crear(new AltaServicio("Lavado de prueba", "POR_KG", "0", "0",
				"Normal", "2000", ""), admin);

		// 4.750 kg = 4750 g exactos.
		mockMvc.perform(post("/catalogo/" + id).with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Lavado de prueba")
				.param("pesoMinimo", "4.750")
				.param("montoMinimo", "75.00"))
			.andExpect(status().is3xxRedirection());

		Servicio guardado = catalogo.porId(id).orElseThrow();
		assertThat(guardado.minimoGramos()).isEqualTo(4750);
		assertThat(guardado.minimoCentavos()).isEqualTo(7500);

		// Cuatro decimales: se rechaza sin guardar.
		mockMvc.perform(post("/catalogo/" + id).with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Lavado de prueba")
				.param("pesoMinimo", "4.7505")
				.param("montoMinimo", "75.00"))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("minimoGramos", CapturaPesos.KILOS_INVALIDOS)))
			.andExpect(content().string(containsString(
					"Escriba los kilos con máximo 3 decimales. Ejemplo: 5 o 4.750")));

		// Texto sin número: el mismo mensaje junto al campo.
		mockMvc.perform(post("/catalogo/" + id).with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Lavado de prueba")
				.param("pesoMinimo", "cinco")
				.param("montoMinimo", "75.00"))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("minimoGramos", CapturaPesos.KILOS_INVALIDOS)));

		Servicio sinCambios = catalogo.porId(id).orElseThrow();
		assertThat(sinCambios.minimoGramos()).isEqualTo(4750);
		assertThat(sinCambios.minimoCentavos()).isEqualTo(7500);
	}

	@Test
	@Order(34)
	void losMinimosSoloAplicanPorKiloYElTipoSeExplicaEnLenguajeClaro() throws Exception {
		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// «Otras reglas» existe, está marcado para por kg y envuelve solo el
		// peso mínimo: el monto mínimo aplica a todos los tipos y queda
		// siempre visible, fuera del bloque (revisión M1).
		int inicio = html.indexOf("<fieldset id=\"otras-reglas\"");
		assertThat(inicio).as("el bloque «Otras reglas» debe estar en la página")
			.isNotNegative();
		String bloque = html.substring(inicio, html.indexOf("</fieldset>", inicio));
		assertThat(bloque).contains("data-solo-tipo=\"POR_KG\"",
				"name=\"pesoMinimo\"", "Peso mínimo (kg)");
		assertThat(bloque).doesNotContain("name=\"montoMinimo\"");

		int monto = html.indexOf("id=\"nuevo-monto-minimo\"");
		assertThat(monto).as("el monto mínimo debe estar en la página").isNotNegative();
		assertThat(monto).isLessThan(inicio);

		// La ayuda del monto mínimo ya no depende del peso.
		String texto = html.replaceAll("\\s+", " ");
		assertThat(texto).contains("Monto mínimo de la orden para este servicio.");
		assertThat(texto).doesNotContain("aunque el peso quede por debajo");

		// La ayuda de cada opción viaja marcada para que el JS la filtre.
		assertThat(html).contains("id=\"ayudas-tipo\"", "data-tipo=\"POR_KG\"");

		// El tipo se explica con ejemplo y los no disponibles, en 2.ª persona.
		assertThat(texto).contains("¿Cómo se cobra este servicio?",
				"Se cobra según el peso. Ejemplo: Lavado, $20.00 por kilo.",
				"La cajera escribe el precio en cada orden y usted lo autoriza. "
						+ "Ejemplo: Costura.",
				"Aún no está disponible: cree cada artículo de tintorería como «Por pieza».",
				"Aún no está disponible: se habilitará cuando exista la calculadora "
						+ "de domicilio.",
				"Ejemplos: Normal, Grande. Para tintorería escriba Único.");

		// El conmutador vive en el JS local (sin JS inline en la página) y
		// los botones se restauran al volver de la caché (revisión L5).
		String js = jsDeLaPantalla();
		assertThat(js).contains("otras-reglas", "data-mostrar", "aria-invalid",
				"Guardando…", "pageshow", "persisted", "data-texto");
	}

	@Test
	@Order(35)
	void elCatalogoNoMuestraLasPalabrasInternasDeLaBase() throws Exception {
		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(html).doesNotContainIgnoringCase("centavos")
			.doesNotContainIgnoringCase("gramos")
			.doesNotContain("Vigente");
	}

	@Test
	@Order(36)
	void losTramosSeCapturanEnPesosYSinColumnaVigente() throws Exception {
		long id = planchadoId();

		// La tabla de la spec, capturada en pesos: sigue siendo no monótona.
		mockMvc.perform(postTramos(id, "ADMINISTRADOR", preciosV7()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=tramos&objeto=*"));

		assertThat(catalogo.porId(id).orElseThrow().tramos())
			.extracting(Tramo::precioTotalCentavos)
			.containsExactlyInAnyOrder(1500L, 3000L, 4500L, 6000L, 7500L, 7000L, 8500L,
					10000L, 11500L, 12000L, 13500L, 12000L);

		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// El texto de la tabla se compone con saltos de línea en la plantilla:
		// se normaliza el espacio para comparar la frase completa.
		assertThat(html.replaceAll("\\s+", " ")).contains(
				"Precio total de la orden según cuántas piezas se planchen. Más de "
						+ "12 piezas: cada docena cobra el precio de 12 y las piezas "
						+ "sobrantes siguen esta tabla. Es normal que la docena (12) "
						+ "cueste menos que 11 piezas.");
		assertThat(html).contains("value=\"15.00\"");
		assertThat(html).doesNotContain("Vigente");
	}

	@Test
	@Order(37)
	void losEstadosSeExplicanEnLenguajeClaroYActivarExigePrecio() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long sinPrecioId = catalogo.crear(new AltaServicio("Sin precio", "POR_PIEZA", "0",
				"0", "", "", ""), admin);
		catalogo.desactivar(sinPrecioId, admin);

		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(html).contains("Disponible", "Sin terminar", "Fuera de uso",
				"Le falta el precio; la cajera aún no lo ve.",
				"Las órdenes antiguas conservan su precio.");

		// El botón de activar de un servicio sin precio viene deshabilitado,
		// con el motivo visible al lado.
		String tarjeta = tarjetaDeServicio(html, sinPrecioId);
		assertThat(tarjeta).contains("disabled",
				"Agregue un precio antes de activar este servicio.");
	}

	@Test
	@Order(38)
	void losAvisosDeExitoLlevanElNombreDelObjeto() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Servicio Aviso")
				.param("tipo", "POR_PIEZA")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "0")
				.param("varianteNombre", "Único")
				.param("variantePrecio", "50.00")
				.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=servicio&objeto=*"));

		mockMvc.perform(get("/catalogo").param("aviso", "servicio")
				.param("objeto", "Servicio Aviso")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(model().attribute("aviso",
					"Servicio \"Servicio Aviso\" guardado."))
			.andExpect(content().string(containsString("Servicio Aviso")));

		mockMvc.perform(get("/catalogo").param("aviso", "variante")
				.param("objeto", "Grande")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(model().attribute("aviso", "Precio de \"Grande\" guardado."));

		mockMvc.perform(get("/catalogo").param("aviso", "tramos")
				.param("objeto", "Planchado")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(model().attribute("aviso",
					"Precios por cantidad de \"Planchado\" guardados."));
	}

	@Test
	@Order(39)
	void laRevisionConservaLoCapturadoTitulaElObjetoYNoTocaLosTramos() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Cojines Grandes", "POR_PIEZA",
				"0", "0", "", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Grande", "2000", "", admin);
		long tramoServicioId = planchadoId();

		String html = mockMvc.perform(precioDeVariante(varianteId, "Grande", "abc", "5.00"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			// El título nombra el objeto que falló.
			.andExpect(model().attribute("edicionTitulo",
					is("Revisa el precio de \"Grande\" (Cojines Grandes)")))
			.andExpect(model().attribute("errores", hasKey("variantePrecio")))
			.andReturn().getResponse().getContentAsString();

		String tarjeta = tarjetaCorregir(html);
		assertThat(tarjeta).contains("Revisa el precio de",
				"value=\"abc\"", "value=\"5.00\"",
				"aria-describedby=\"corregir-variante-precio-error\"");
		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(2000));

		// Los tramos siguen ahí, con lo guardado y sin tocar.
		String tramos = seccionTramos(html);
		assertThat(contar(tramos, "name=\"precios[")).isEqualTo(12);
		assertThat(tramos).contains("value=\"15.00\"");
		assertThat(catalogo.porId(tramoServicioId).orElseThrow().tramos())
			.filteredOn(t -> t.desde() == 1)
			.singleElement()
			.satisfies(t -> assertThat(t.precioTotalCentavos()).isEqualTo(1500));
	}

	@Test
	@Order(40)
	void elFocoInicialEstaEnElNombreDelServicio() throws Exception {
		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		int nombre = html.indexOf("id=\"nuevo-nombre\"");
		assertThat(nombre).as("el campo de nombre debe estar en la página").isNotNegative();
		assertThat(html.substring(nombre, Math.min(html.length(), nombre + 200)))
			.contains("autofocus");
		assertThat(html).contains("Nombre del servicio");
	}

	@Test
	@Order(41)
	void losPreciosSonFilasEnLineaSinDetallesRepetidosNiClaseDestructiva() throws Exception {
		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Filas editables con «Guardar precio» y «Agregar precio» al pie.
		assertThat(html).contains("Guardar precio", "Agregar precio",
				"name=\"varianteNombre\"", "name=\"variantePrecio\"",
				"name=\"varianteComision\"");
		// El botón «Agregar precio» apunta a su fila, que el JS oculta al cargar.
		assertThat(html).contains("data-mostrar=\"nuevo-precio-");
		// El nombre del precio viene sugerido en el alta.
		assertThat(html).contains("value=\"Único\"");
		// Sin los «details» por variante y sin la clase de confirmación
		// destructiva en acciones que no borran nada.
		assertThat(html).doesNotContain("<summary>Editar ",
				"details class=\"confirmacion\"");
	}

	@Test
	@Order(42)
	void laFilaDePrecioDeAltaEsOpcionalAunqueVengaElNombreSugerido() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Borrador Nuevo")
				.param("tipo", "POR_PIEZA")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "0")
				// Lo que trae precargado el formulario, sin monto capturado.
				.param("varianteNombre", "Único")
				.param("variantePrecio", "")
				.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=servicio&objeto=*"));

		assertThat(catalogo.todos())
			.filteredOn(s -> s.nombre().equals("Borrador Nuevo"))
			.singleElement()
			.satisfies(s -> {
				assertThat(s.estado()).isEqualTo("Borrador");
				assertThat(s.variantes()).isEmpty();
			});
	}

	@Test
	@Order(43)
	void elRangoDePrecioSeDiceEnPesosDentroDeLaPantalla() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Rango", "POR_PIEZA", "0", "0",
				"", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "6000", "", admin);

		// $1,000.01 supera el tope del servicio: el mensaje sale en pesos con
		// sus dos cotas y la palabra interna no aparece en la página.
		String html = mockMvc.perform(precioDeVariante(varianteId, "Único", "1000.01", ""))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores", hasKey("variantePrecio")))
			.andReturn().getResponse().getContentAsString();

		assertThat(html).contains("El precio debe estar entre $0.00 y $1,000.00.");
		assertThat(html).doesNotContainIgnoringCase("centavos");
		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(6000));
	}

	// ---------------------------------- revisiones M2, M3, M4 y L1 a L4

	@Test
	@Order(44)
	void elBloqueDePesoMinimoNoSeOcultaCuandoTraeUnError() throws Exception {
		String html = mockMvc.perform(post("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Sin kilo")
				.param("tipo", "POR_PIEZA")
				.param("pesoMinimo", "cinco")
				.param("montoMinimo", "75.00"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(model().attribute("errores", hasKey("minimoGramos")))
			.andReturn().getResponse().getContentAsString();

		// El bloque trae el error marcado: el JS debe dejarlo visible y
		// habilitado para que se pueda corregir y reciba el foco (M2).
		int inicio = html.indexOf("<fieldset id=\"otras-reglas\"");
		assertThat(inicio).as("el bloque «Otras reglas» debe estar en la página")
			.isNotNegative();
		String bloque = html.substring(inicio, html.indexOf("</fieldset>", inicio));
		assertThat(bloque).contains("aria-invalid=\"true\"", "value=\"cinco\"",
				"nuevo-peso-minimo-error");

		// La regla vive en el JS local: nunca oculta un bloque con error y
		// deshabilita los campos cuando sí lo oculta.
		String js = jsDeLaPantalla();
		assertThat(js).contains("otras-reglas", "aria-invalid=\"true\"",
				"campo.disabled = !habilitar");

		assertThat(catalogo.todos()).extracting(Servicio::nombre)
			.doesNotContain("Sin kilo");
	}

	@Test
	@Order(45)
	void elNombreConScriptSePintaEscapadoEnElAvisoYEnEl422() throws Exception {
		String nombreMalicioso = "Cortina <script>alert(1)</script> & \"x\"";
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", nombreMalicioso)
				.param("tipo", "POR_PIEZA")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "0")
				.param("varianteNombre", "")
				.param("variantePrecio", "")
				.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=servicio&objeto=*"));

		long id = catalogo.todos().stream()
			.filter(s -> s.nombre().equals(nombreMalicioso))
			.map(Servicio::id)
			.findFirst()
			.orElseThrow();

		// El aviso de éxito lleva el nombre ya escapado.
		String aviso = mockMvc.perform(get("/catalogo")
				.param("aviso", "servicio")
				.param("objeto", nombreMalicioso)
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(aviso).contains("&lt;script&gt;", "&quot;")
			.doesNotContain("<script>alert");

		// El 422 al activar el borrador, también escapado.
		String error = mockMvc.perform(post("/catalogo/" + id + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andReturn().getResponse().getContentAsString();

		assertThat(error).contains("&lt;script&gt;", "&quot;")
			.doesNotContain("<script>alert")
			.doesNotContain("Corrija los campos marcados");
	}

	@Test
	@Order(46)
	void unAltaConCapturaInvalidaResponde422ConservandoLoCapturado() throws Exception {
		String html = mockMvc.perform(post("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Conservado")
				.param("tipo", "POR_PIEZA")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "75.00")
				.param("varianteNombre", "Único")
				.param("variantePrecio", "20.005")
				.param("varianteComision", "5.00"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(model().attribute("errores", hasKey("variantePrecio")))
			.andExpect(model().attribute("form", hasProperty("nombre", is("Conservado"))))
			.andExpect(model().attribute("form", hasProperty("tipo", is("POR_PIEZA"))))
			.andExpect(model().attribute("form", hasProperty("variantePrecio", is("20.005"))))
			.andExpect(model().attribute("form", hasProperty("varianteComision", is("5.00"))))
			.andExpect(model().attribute("form", hasProperty("varianteNombre", is("Único"))))
			.andExpect(model().attribute("form", hasProperty("montoMinimo", is("75.00"))))
			.andReturn().getResponse().getContentAsString();

		// Todo lo tecleado sigue en el HTML, con el error junto al campo.
		assertThat(html).contains("value=\"Conservado\"", "value=\"20.005\"",
				"value=\"5.00\"", "value=\"75.00\"", "value=\"Único\"",
				"aria-describedby=\"nuevo-variante-precio-error\"");
		int opcion = html.indexOf("value=\"POR_PIEZA\"");
		assertThat(opcion).as("el tipo elegido debe seguir en la página").isNotNegative();
		assertThat(html.substring(opcion, Math.min(html.length(), opcion + 140)))
			.contains("selected");

		assertThat(catalogo.todos()).extracting(Servicio::nombre)
			.doesNotContain("Conservado");
	}

	@Test
	@Order(47)
	void elRangoSeDiceEntreLasDosCotasEnPesos() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Cotas", "POR_PIEZA", "0", "0",
				"", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "6000", "", admin);

		// Precio negativo: el dominio responde con su rango y la capa web lo
		// pinta con las dos cotas en pesos (revisión L1).
		mockMvc.perform(precioDeVariante(varianteId, "Único", "-5", ""))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("variantePrecio",
							"El precio debe estar entre $0.00 y $1,000.00.")))
			.andExpect(content().string(
					containsString("El precio debe estar entre $0.00 y $1,000.00.")))
			.andExpect(content().string(not(containsString("centavos"))));

		// Comisión negativa: el mismo rango con su propio sujeto.
		mockMvc.perform(precioDeVariante(varianteId, "Único", "20.00", "-5"))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("varianteComision",
							"La comisión debe estar entre $0.00 y $1,000.00.")));

		// El mínimo de cobro no tiene tope superior: su mensaje del dominio
		// ya viene sin unidad y se pinta tal cual.
		mockMvc.perform(post("/catalogo/" + servicioId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Cotas")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "-5"))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("minimoCentavos", "Debe ser mayor o igual a 0.")));
	}

	@Test
	@Order(48)
	void laComisionYLosTramosNoFiltranLaPalabraInterna() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Sin Filtro", "POR_PIEZA", "0",
				"0", "", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "6000", "", admin);

		// Comisión: el rango del dominio se reexpresa en pesos.
		String comision = mockMvc.perform(precioDeVariante(varianteId, "Único", "20.00", "-5"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(comision).contains("La comisión debe estar entre $0.00 y $1,000.00.")
			.doesNotContainIgnoringCase("centavos");

		// Tramos: la tabla incompleta también sale sin la palabra interna.
		List<String> once = new ArrayList<>(preciosV7());
		once.remove(11);
		String tramos = mockMvc.perform(postTramos(planchadoId(), "ADMINISTRADOR", once))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(tramos).contains("Complete los 12 precios.")
			.doesNotContainIgnoringCase("centavos");
	}

	@Test
	@Order(49)
	void losCamposQueNoSonPrecioPidenUnMontoNeutro() throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long servicioId = catalogo.crear(new AltaServicio("Neutro", "POR_PIEZA", "0", "0",
				"", "", ""), admin);
		long varianteId = catalogo.agregarVariante(servicioId, "Único", "6000", "", admin);

		// Comisión: mensaje de monto, no de precio (revisión L4).
		mockMvc.perform(precioDeVariante(varianteId, "Único", "20.00", "veinte"))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("varianteComision", CapturaPesos.MONTO_INVALIDO_NEUTRO)))
			.andExpect(content().string(containsString(CapturaPesos.MONTO_INVALIDO_NEUTRO)));

		// Monto mínimo: el mismo mensaje neutro.
		mockMvc.perform(post("/catalogo/" + servicioId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Neutro")
				.param("pesoMinimo", "0")
				.param("montoMinimo", "veinte"))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("minimoCentavos", CapturaPesos.MONTO_INVALIDO_NEUTRO)));

		// El precio sigue pidiendo su propio mensaje.
		mockMvc.perform(precioDeVariante(varianteId, "Único", "veinte", ""))
			.andExpect(status().isOk())
			.andExpect(model().attribute("errores",
					hasEntry("variantePrecio", CapturaPesos.MONTO_INVALIDO)));
	}

	@Test
	@Order(50)
	void editarSinElPesoMinimoLoTomaComoCeroPorqueElCampoPuedeEstarDeshabilitado()
			throws Exception {
		var admin = usuarios.porUsername("duenio").orElseThrow();
		long id = catalogo.crear(new AltaServicio("Sin Bloque", "POR_PIEZA", "0", "0",
				"", "", ""), admin);

		// El JS deshabilita el peso mínimo para los tipos que no son por kilo
		// y el campo no viaja en el envío (revisión M2): el servidor lo toma
		// como 0, que es el valor que usa la fórmula de por kilo.
		mockMvc.perform(post("/catalogo/" + id)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("nombre", "Sin Bloque")
				.param("montoMinimo", "75.00"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/catalogo?aviso=editado&objeto=*"));

		Servicio editado = catalogo.porId(id).orElseThrow();
		assertThat(editado.minimoGramos()).isZero();
		assertThat(editado.minimoCentavos()).isEqualTo(7500);
	}

	@Test
	@Order(51)
	void pulidoVisualElCatalogoTieneUnSoloPrimarioYSinCodigoVisible() throws Exception {
		String html = mockMvc.perform(get("/catalogo")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Solo «Crear servicio» es primario; los guardados por fila son
		// secundarios y el código del servicio ya no se muestra.
		assertThat(contar(html, "class=\"primario\"")).isEqualTo(1);
		assertThat(html).contains("class=\"secundario\">Guardar precio</button>",
				"aria-current=\"page\"", "Saltar al contenido");
		assertThat(html).doesNotContain(">LAVADO<", ">POR_KG<");
	}

	// --------------------------------------------------------------- auxiliares

	/** El JS local, leído en UTF-8: los recursos estáticos no declaran charset. */
	private String jsDeLaPantalla() throws Exception {
		return mockMvc.perform(get("/js/lava.js"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
	}

	private long planchadoId() {
		return catalogo.todos().stream()
			.filter(s -> s.codigo().equals("PLANCHADO"))
			.findFirst()
			.orElseThrow()
			.id();
	}

	/** La tabla de la spec §5.6, en pesos, como la escribe el administrador. */
	private static List<String> preciosV7() {
		return new ArrayList<>(List.of("15.00", "30.00", "45.00", "60.00", "75.00",
				"70.00", "85.00", "100.00", "115.00", "120.00", "135.00", "120.00"));
	}

	/** La misma tabla en enteros, para llamar al servicio directamente. */
	private static List<String> preciosV7Centavos() {
		return new ArrayList<>(List.of("1500", "3000", "4500", "6000", "7500", "7000",
				"8500", "10000", "11500", "12000", "13500", "12000"));
	}

	/** POST de precio de una variante, en pesos. */
	private static MockHttpServletRequestBuilder precioDeVariante(long varianteId,
			String nombre, String precio, String comision) {
		return post("/catalogo/variantes/" + varianteId)
			.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("varianteNombre", nombre)
			.param("variantePrecio", precio)
			.param("varianteComision", comision);
	}

	/**
	 * POST de la tabla de tramos con el usuario del rol indicado. Los precios
	 * viajan como {@code precios[n]}, igual que los nombra la plantilla.
	 */
	private static MockHttpServletRequestBuilder postTramos(long servicioId, String rol,
			List<String> precios) {
		String username = switch (rol) {
			case "OPERADOR" -> "operadora.uno";
			case "SOPORTE" -> "soporte.uno";
			default -> "duenio";
		};
		MockHttpServletRequestBuilder peticion = post("/catalogo/" + servicioId + "/tramos")
			.with(user(username).roles(rol))
			.with(csrf());
		for (int i = 0; i < precios.size(); i++) {
			peticion.param("precios[" + i + "]", precios.get(i));
		}
		return peticion;
	}

	/**
	 * El bloque HTML de la sección de tramos. Se acota ahí para no mezclar
	 * coincidencias de otros formularios o del título de la tarjeta.
	 */
	private static String seccionTramos(String html) {
		int inicio = html.indexOf("<h2>Tramos por cantidad");
		assertThat(inicio).as("la tarjeta de tramos debe estar en la página")
			.isNotNegative();
		int fin = html.indexOf("</section>", inicio);
		assertThat(fin).as("la tarjeta de tramos debe cerrar su sección").isPositive();
		return html.substring(inicio, fin);
	}

	private static int contar(String texto, String aguja) {
		int total = 0;
		for (int i = texto.indexOf(aguja); i >= 0; i = texto.indexOf(aguja, i + aguja.length())) {
			total++;
		}
		return total;
	}

	/**
	 * El bloque HTML de la tarjeta de revisión. Se acota ahí porque la lista de
	 * servicios repite los mismos formularios y una búsqueda global daría un
	 * falso positivo.
	 */
	private static String tarjetaCorregir(String html) {
		int inicio = html.indexOf("<h2>Revisa ");
		assertThat(inicio).as("la tarjeta de revisión debe estar en la página")
			.isNotNegative();
		int fin = html.indexOf("</section>", inicio);
		assertThat(fin).as("la tarjeta de revisión debe cerrar su sección").isPositive();
		return html.substring(inicio, fin);
	}

	/** El bloque HTML de la tarjeta de un servicio, por su id. */
	private static String tarjetaDeServicio(String html, long servicioId) {
		int inicio = html.indexOf("id=\"servicio-" + servicioId + "\"");
		assertThat(inicio).as("la tarjeta del servicio %s debe estar en la página",
				servicioId).isNotNegative();
		int fin = html.indexOf("</article>", inicio);
		assertThat(fin).as("la tarjeta del servicio debe cerrarse").isPositive();
		return html.substring(inicio, fin);
	}

}
