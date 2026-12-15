package com.lavacontrol.identity.web;

import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Sesión caducada y páginas de error amigables (ADR-059): un POST con el CSRF
 * de otra sesión —lo que pasa tras reiniciar el servidor, porque las sesiones
 * son en memoria— debe redirigir al login con su aviso, nunca responder
 * {@code {"status":999}} ni JSON; y una ruta inexistente debe responder una
 * página en español con su status. La base es un archivo SQLite real.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CsrfYErroresMockMvcTest {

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
	private UsuarioService usuarios;

	@Autowired
	private UsuarioRepository repositorio;

	@Autowired
	private JdbcClient jdbc;

	private MockMvc mockMvc;

	@BeforeEach
	void preparar() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		if (repositorio.contarTodos() == 0) {
			usuarios.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
		}
	}

	// ------------------------------------------------------- CSRF rancio

	@Test
	@Order(1)
	void loginConElCsrfDeOtraSesionRedirigeAlLoginSinCrearSesion() throws Exception {
		// El token real que el navegador usaría, extraído del formulario.
		MvcResult pagina = mockMvc.perform(get("/login"))
			.andExpect(status().isOk())
			.andReturn();
		String tokenAjeno = parametro(pagina.getResponse().getContentAsString(), "_csrf");
		assertThat(tokenAjeno).isNotBlank();

		// Lo mismo que tras reiniciar el servidor: otra sesión con el token
		// de la anterior. El token sigue rechazándose, pero la respuesta del
		// navegador es un redirect al login, no JSON con status999 (ADR-059).
		MockHttpSession otraSesion = new MockHttpSession();
		mockMvc.perform(post("/login").session(otraSesion)
				.accept(MediaType.TEXT_HTML)
				.param("_csrf", tokenAjeno)
				.param("username", "duenio")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?csrf"));

		// No se creó ninguna sesión autenticada con ese intento.
		mockMvc.perform(get("/").session(otraSesion))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login"));
	}

	@Test
	@Order(2)
	void postAutenticadoConCsrfRancioRedirigeAlLoginSinEjecutarLaAccion() throws Exception {
		MvcResult acceso = mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "duenio")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/"))
			.andReturn();
		MockHttpSession sesion = (MockHttpSession) acceso.getRequest().getSession(false);
		assertThat(sesion).isNotNull();

		// Token rancio (de otra sesión o manipulado): la mutación no corre y
		// el navegador recibe el redirect con aviso (ADR-059).
		long ordenesAntes = contarOrdenes();
		mockMvc.perform(post("/ordenes/nueva").session(sesion)
				.accept(MediaType.TEXT_HTML)
				.param("_csrf", "token-rancio-de-otra-sesion")
				.param("clienteId", "1")
				.param("lineas[0].servicioId", "1")
				.param("lineas[0].pesoGramos", "6.2"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?expired"));

		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);

		// La sesión sigue autenticada: el redirect es solo el aviso.
		mockMvc.perform(get("/").session(sesion).with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk());
	}

	// ------------------------------------------------- páginas de error

	@Test
	@Order(3)
	void unaRutaInexistenteRespondeUnaPaginaAmigableEnEspanol() throws Exception {
		mockMvc.perform(get("/ruta/que/no/existe")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isNotFound())
			.andExpect(content().string(containsString("Página no encontrada")))
			.andExpect(content().string(not(containsString("\"status\""))));
	}

	// ------------------------------------------------- páginas de error

	@Test
	@Order(5)
	void laPaginaAmigableTraduceElEstadoDelDispatchASpanol() throws Exception {
		// En producción el contenedor llama a /error/amigable con los
		// atributos del dispatch; MockMvc no hace ese dispatch, así que se
		// invoca directo con los mismos atributos (ADR-059).
		mockMvc.perform(get("/error/amigable")
				.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
				.requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/ruta/que/no/existe"))
			.andExpect(status().isNotFound())
			.andExpect(content().string(containsString("Página no encontrada")))
			.andExpect(content().string(not(containsString("\"status\""))));

		mockMvc.perform(get("/error/amigable")
				.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 403))
			.andExpect(status().isForbidden())
			.andExpect(content().string(containsString(
					"No tiene permiso para ver esta pantalla")));

		// Sin atributo de estado (el caso del JSON con999): asume500 y lo
		// deja escrito en la respuesta.
		mockMvc.perform(get("/error/amigable"))
			.andExpect(status().isInternalServerError())
			.andExpect(content().string(containsString("Algo salió mal")));

		// L3: un código de estado fuera del rango HTTP válido tampoco se
		// propaga: la página amigable responde500.
		mockMvc.perform(get("/error/amigable")
				.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 999))
			.andExpect(status().isInternalServerError())
			.andExpect(content().string(containsString("Algo salió mal")));

		mockMvc.perform(get("/error/amigable")
				.requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 99))
			.andExpect(status().isInternalServerError())
			.andExpect(content().string(containsString("Algo salió mal")));
	}

	@Test
	@Order(6)
	void elEndpointDeActuatorSigueRespondiendoJson() throws Exception {
		mockMvc.perform(get("/actuator/health"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("\"status\":\"UP\"")));
	}

	// ---------------------------------------- avisos del login intactos

	@Test
	@Order(4)
	void elLoginSigueRespondiendoIgualConCredencialesCorrectasEIncorrectas() throws Exception {
		// Correcto:302 al Panel.
		mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "duenio")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/"));

		// Incorrecto: /login?error con su aviso, sin revelar detalles.
		mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "duenio")
				.param("password", "clave-mala-123"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?error"));

		// MockMvc no arma parámetros sin valor en la query; con "" se simula
		// exactamente lo que el contenedor entrega para /login?error.
		mockMvc.perform(get("/login").param("error", ""))
			.andExpect(status().isOk())
			.andExpect(view().name("login"))
			.andExpect(content().string(containsString("Usuario o contraseña incorrectos.")));

		// Y el aviso de sesión caducada se pinta para los redirects nuevos.
		mockMvc.perform(get("/login").param("csrf", ""))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Su sesión caducó. Vuelva a iniciar sesión.")));

		// ?expired conserva su aviso existente, con el mismo cierre.
		mockMvc.perform(get("/login").param("expired", ""))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Vuelva a iniciar sesión.")));
	}


	// ------------------------------------------------------------- auxiliar

	private long contarOrdenes() {
		return jdbc.sql("SELECT COUNT(*) FROM orden").query(Long.class).single();
	}

	/** Lee un campo renderizado en un HTML (patrón del 3A). */
	private static String parametro(String html, String nombre) {
		Matcher etiqueta = Pattern
			.compile("<input[^>]*name=\"" + Pattern.quote(nombre) + "\"[^>]*>")
			.matcher(html);
		assertThat(etiqueta.find())
			.as("el campo %s viene renderizado en la respuesta", nombre)
			.isTrue();
		Matcher valor = Pattern.compile("value=\"([^\"]*)\"").matcher(etiqueta.group());
		assertThat(valor.find()).as("el campo %s trae su value", nombre).isTrue();
		return valor.group(1);
	}

}
