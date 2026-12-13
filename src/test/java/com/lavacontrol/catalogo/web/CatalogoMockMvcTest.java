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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * MockMvc del catálogo (spec §5.4, §12 y §16.3): solo el administrador entra,
 * el operador y soporte reciben 403, el POST exige CSRF en cada ruta de
 * escritura, un alta inválida repinta con errores (conservando lo capturado),
 * un borrador no se activa (422), un id inexistente responde 404 y el enlace
 * del menú solo aparece para el administrador.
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
			.andExpect(model().attributeExists("servicios", "tipos", "form", "errores"))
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
			.param("minimoGramos", "0")
			.param("minimoCentavos", "0")
			.param("varianteNombre", "Individual")
			.param("variantePrecio", "14000")
			.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=servicio"));

		Servicio creado = catalogo.todos().stream()
			.filter(s -> s.nombre().equals("Mantas de algodón"))
			.findFirst()
			.orElseThrow();
		assertThat(creado.estado()).isEqualTo("Activo");
		assertThat(creado.variantes()).hasSize(1);
	}

	@Test
	@Order(6)
	void unAltaInvalidaRepintaElFormularioConElErrorDelCampo() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("nombre", "  ")
			.param("tipo", "POR_KG")
			.param("minimoGramos", "0")
			.param("minimoCentavos", "0"))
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
			.param("minimoGramos", "0")
			.param("minimoCentavos", "0"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("tipo")));
	}

	@Test
	@Order(8)
	void activarUnBorradorResponde422ConElMotivo() throws Exception {
		long id = catalogo.crear(new AltaServicio("Bordado", "POR_PIEZA", "0", "0",
				"", "", ""), usuarios.porUsername("duenio").orElseThrow());

		mockMvc.perform(post("/catalogo/" + id + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("precio")));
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
			.andExpect(redirectedUrl("/catalogo?aviso=estado"));

		assertThat(catalogo.porId(tenis.id()).orElseThrow().activo()).isFalse();
	}

	@Test
	@Order(10)
	void elOperadorNoPuedeEscribirEnElCatalogo() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("nombre", "Intruso")
			.param("tipo", "POR_KG")
			.param("minimoGramos", "0")
			.param("minimoCentavos", "0"))
			.andExpect(status().isForbidden());

		assertThat(catalogo.todos()).extracting(Servicio::nombre).doesNotContain("Intruso");
	}

	@Test
	@Order(11)
	void elPostSinCsrfResponde403() throws Exception {
		mockMvc.perform(post("/catalogo").with(user("duenio").roles("ADMINISTRADOR"))
			.param("nombre", "Sin token")
			.param("tipo", "POR_KG")
			.param("minimoGramos", "0")
			.param("minimoCentavos", "0"))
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
			.param("minimoGramos", "0")
			.param("minimoCentavos", "12000"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=editado"));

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
			.param("minimoGramos", "0")
			.param("minimoCentavos", "0"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("nombre")))
			.andExpect(model().attribute("edicion", hasProperty("servicioId", is(id))))
			.andExpect(model().attribute("edicion", hasProperty("nombre", is("  "))))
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
				.param("variantePrecio", "8000")
				.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=variante"));

		assertThat(catalogo.porId(id).orElseThrow().estado()).isEqualTo("Activo");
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
				.param("variantePrecio", "25000"))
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

		mockMvc.perform(post("/catalogo/variantes/" + varianteId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("varianteNombre", "Par")
				.param("variantePrecio", "16000")
				.param("varianteComision", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=variante"));
		assertThat(catalogo.porId(servicioId).orElseThrow().variantes())
			.singleElement()
			.satisfies(v -> assertThat(v.precioCentavos()).isEqualTo(16000));

		mockMvc.perform(post("/catalogo/variantes/" + varianteId + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=estado"));
		assertThat(catalogo.porId(servicioId).orElseThrow().vendible()).isFalse();

		mockMvc.perform(post("/catalogo/variantes/" + varianteId + "/activar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=estado"));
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
			.andExpect(redirectedUrl("/catalogo?aviso=estado"));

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
				.param("minimoGramos", "0")
				.param("minimoCentavos", "0"))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/999999/activar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/catalogo/variantes/999999")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf())
				.param("varianteNombre", "Único")
				.param("variantePrecio", "1000"))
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
				.param("variantePrecio", "1000"))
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
				.param("minimoGramos", "0")
				.param("minimoCentavos", "0"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/" + servicioId + "/variantes")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("varianteNombre", "Chico")
				.param("variantePrecio", "5000"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/catalogo/variantes/" + varianteId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("varianteNombre", "Único")
				.param("variantePrecio", "8000"))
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

		String html = mockMvc.perform(post("/catalogo/variantes/" + varianteId)
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("varianteNombre", "Chico")
				.param("variantePrecio", "no-es-numero")
				.param("varianteComision", "500"))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("variantePrecio")))
			.andExpect(model().attribute("edicion", hasProperty("varianteId", is(varianteId))))
			.andExpect(model().attribute("edicion",
					hasProperty("variantePrecio", is("no-es-numero"))))
			.andExpect(model().attribute("edicion",
					hasProperty("varianteComision", is("500"))))
			.andExpect(model().attribute("edicion", hasProperty("varianteNueva", is(false))))
			.andExpect(model().attribute("form", hasProperty("variantePrecio", nullValue())))
			.andReturn().getResponse().getContentAsString();

		String tarjeta = tarjetaCorregir(html);
		assertThat(tarjeta).contains("action=\"/catalogo/variantes/" + varianteId + "\"",
				"id=\"corregir-variante-precio\"", "value=\"no-es-numero\"");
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
		precios.set(0, "1600");

		mockMvc.perform(postTramos(id, "ADMINISTRADOR", precios))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/catalogo?aviso=tramos"));

		assertThat(catalogo.porId(id).orElseThrow().tramos())
			.filteredOn(t -> t.desde() == 1)
			.singleElement()
			.satisfies(t -> assertThat(t.precioTotalCentavos()).isEqualTo(1600));

		// Se restituye la tabla de la spec para no alterar el resto de pruebas.
		precios.set(0, "1500");
		tramosServicio.guardar(id, precios, usuarios.porUsername("duenio").orElseThrow());
	}

	@Test
	@Order(25)
	void unaTablaDeTramosIncompletaRepintaConElErrorYLoCapturado() throws Exception {
		long id = planchadoId();
		List<String> once = new ArrayList<>(preciosV7());
		once.set(2, "1999");
		once.remove(11);

		mockMvc.perform(postTramos(id, "ADMINISTRADOR", once))
			.andExpect(status().isOk())
			.andExpect(view().name("catalogo"))
			.andExpect(model().attribute("errores", hasKey("tramos")))
			.andExpect(content().string(containsString("value=\"1999\"")));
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
			peticion.param("precios[" + i + "]", "1500");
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
		// inactivo sin precio vigente, para poder reparar la tabla.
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

			int hueco = tarjeta.indexOf("name=\"precios[4]\"");
			assertThat(hueco).as("la fila hueca debe seguir en el formulario").isNotNegative();
			assertThat(tarjeta.substring(hueco, hueco + 220)).contains("value=\"\"");

			// Un «—» en el título y otro en la celda «Vigente» del inactivo.
			assertThat(contar(tarjeta, "—")).isGreaterThanOrEqualTo(2);
		}
		finally {
			// Se restituye la tabla de la spec (inserta el 5 y reactiva el 6).
			tramosServicio.guardar(id, preciosV7(),
					usuarios.porUsername("duenio").orElseThrow());
		}
	}

	private long planchadoId() {
		return catalogo.todos().stream()
			.filter(s -> s.codigo().equals("PLANCHADO"))
			.findFirst()
			.orElseThrow()
			.id();
	}

	/** La tabla de la spec §5.6, como texto capturado por el formulario. */
	private static List<String> preciosV7() {
		return new ArrayList<>(List.of("1500", "3000", "4500", "6000", "7500", "7000",
				"8500", "10000", "11500", "12000", "13500", "12000"));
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
	 * El bloque HTML de la tarjeta «Corregir». Se acota ahí porque la lista de
	 * servicios repite los mismos formularios y una búsqueda global daría un
	 * falso positivo.
	 */
	private static String tarjetaCorregir(String html) {
		int inicio = html.indexOf("<h2>Corregir</h2>");
		assertThat(inicio).as("la tarjeta «Corregir» debe estar en la página")
			.isNotNegative();
		int fin = html.indexOf("</section>", inicio);
		assertThat(fin).as("la tarjeta «Corregir» debe cerrar su sección").isPositive();
		return html.substring(inicio, fin);
	}

}
