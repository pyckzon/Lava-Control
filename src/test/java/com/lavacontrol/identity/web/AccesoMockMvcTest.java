package com.lavacontrol.identity.web;

import com.lavacontrol.audit.AuditoriaFila;
import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Spec §13: el acceso deja {@code LOGIN_OK}, {@code LOGIN_FALLO} y
 * {@code LOGOUT} en la cadena de auditoría, con el contenido exacto y sin
 * revelar contraseñas. La base es un archivo SQLite real, así que cada
 * aserción se lee de la tabla, no de un doble.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AccesoMockMvcTest {

	private static final String CLAVE = "clave-segura-12";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private WebApplicationContext contexto;

	private MockMvc mockMvc;

	@BeforeEach
	void prepararMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
	}

	@Autowired
	private UsuarioService usuarios;

	@Autowired
	private UsuarioRepository repositorio;

	@Autowired
	private AuditoriaRepository auditoria;

	@Autowired
	private AuditoriaService cadena;

	@Autowired
	private PasswordEncoder codificador;

	private long adminId;

	@BeforeEach
	void preparar() {
		// La base en archivo persiste entre métodos: el alta ocurre una sola vez.
		if (repositorio.contarTodos() == 0) {
			adminId = usuarios.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			repositorio.insertar("retirada", codificador.encode(CLAVE), "Retirada",
					Rol.OPERADOR, false, Instant.parse("2026-12-08T09:00:00Z"));
		}
		else {
			adminId = repositorio.porUsername("duenio").orElseThrow().id();
		}
	}

	// ------------------------------------------------------------- LOGIN_OK

	@Test
	@Order(1)
	void loginCorrectoRespondeALaRaizYDejaLoginOkConElIdDelUsuario() throws Exception {
		mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "duenio")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/"));

		EventoAuditoria evento = ultimo("LOGIN_OK");
		assertThat(evento.entidad()).isEqualTo("USUARIO");
		assertThat(evento.entidadId()).isEqualTo(String.valueOf(adminId));
		assertThat(evento.actorId()).isEqualTo(adminId);
		assertThat(evento.despues())
			.isEqualTo("{\"rol\":\"ADMINISTRADOR\",\"username\":\"duenio\"}")
			.doesNotContain(CLAVE)
			.doesNotContain("password");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// ---------------------------------------------------------- LOGIN_FALLO

	@Test
	@Order(2)
	void loginIncorrectoRespondeAlaPaginaDeErrorYDejaLoginFalloSinActor() throws Exception {
		mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "duenio")
				.param("password", "clave-mala-123"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?error"));

		EventoAuditoria evento = ultimo("LOGIN_FALLO");
		assertThat(evento.actorId()).isNull();
		assertThat(evento.entidad()).isEqualTo("USUARIO");
		assertThat(evento.entidadId()).isEqualTo("duenio");
		assertThat(evento.despues())
			.isEqualTo("{\"username\":\"duenio\"}")
			.doesNotContain("clave-mala-123");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(3)
	void loginDeUsuarioInexistenteNoSeDistingueDelDesactivado() throws Exception {
		long fallosAntes = contar("LOGIN_FALLO");

		MvcResult inexistente = mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "fantasma")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?error"))
			.andReturn();

		MvcResult desactivado = mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "retirada")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?error"))
			.andReturn();

		// Misma respuesta HTTP para los dos casos: no se puede enumerar cuentas.
		assertThat(desactivado.getResponse().getRedirectedUrl())
			.isEqualTo(inexistente.getResponse().getRedirectedUrl());
		assertThat(contar("LOGIN_FALLO")).isEqualTo(fallosAntes + 2);

		// buscar() devuelve el más reciente primero.
		List<EventoAuditoria> fallos = dosMasRecientes("LOGIN_FALLO");
		EventoAuditoria desactivadoEvent = fallos.get(0);
		EventoAuditoria inexistenteEvent = fallos.get(1);

		assertThat(inexistenteEvent.actorId()).isNull();
		assertThat(inexistenteEvent.entidadId()).isEqualTo("fantasma");
		assertThat(inexistenteEvent.despues()).isEqualTo("{\"username\":\"fantasma\"}");

		assertThat(desactivadoEvent.actorId()).isNull();
		assertThat(desactivadoEvent.entidadId()).isEqualTo("retirada");
		assertThat(desactivadoEvent.despues()).isEqualTo("{\"username\":\"retirada\"}");

		// Ninguno de los dos eventos distingue el motivo del rechazo.
		assertThat(inexistenteEvent.despues())
			.doesNotContain("desactivado")
			.doesNotContain("incorrectos");
		assertThat(desactivadoEvent.despues())
			.doesNotContain("desactivado")
			.doesNotContain("incorrectos");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// --------------------------------------------------------------- LOGOUT

	@Test
	@Order(4)
	void logoutRespondeALaPaginaDeAccesoYDejaLogoutConElIdDelUsuario() throws Exception {
		MvcResult acceso = mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "duenio")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/"))
			.andReturn();
		MockHttpSession sesion = (MockHttpSession) acceso.getRequest().getSession(false);
		assertThat(sesion).isNotNull();

		mockMvc.perform(post("/logout").with(csrf()).session(sesion))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?logout"));

		EventoAuditoria evento = ultimo("LOGOUT");
		assertThat(evento.entidad()).isEqualTo("USUARIO");
		assertThat(evento.entidadId()).isEqualTo(String.valueOf(adminId));
		assertThat(evento.actorId()).isEqualTo(adminId);
		assertThat(evento.despues()).isNull();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(5)
	void getLoginRespondeFormulario() throws Exception {
		mockMvc.perform(get("/login"))
			.andExpect(status().isOk())
			.andExpect(view().name("login"));
	}

	// --------------------------------------------------------------- auxiliar

	private long contar(String accion) {
		return auditoria.contar(null, accion, null, null, null);
	}

	/** Los dos eventos más recientes de esa acción, del más reciente al más antiguo. */
	private List<EventoAuditoria> dosMasRecientes(String accion) {
		List<AuditoriaFila> encontrados = auditoria.buscar(null, accion, null, null, null, 2, 0);
		assertThat(encontrados).as("eventos %s", accion).hasSize(2);
		return encontrados.stream()
			.map(AuditoriaFila::evento)
			.toList();
	}

	/** El evento más reciente de esa acción, leído de la base real. */
	private EventoAuditoria ultimo(String accion) {
		List<AuditoriaFila> encontrados = auditoria.buscar(null, accion, null, null, null, 5, 0);
		assertThat(encontrados).as("eventos %s", accion).isNotEmpty();
		return encontrados.get(0).evento();
	}

}
