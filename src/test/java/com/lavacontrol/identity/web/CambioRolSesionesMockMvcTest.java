package com.lavacontrol.identity.web;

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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ADR-043 sobre la base real y el {@link SessionRegistry} real: al cambiar un
 * rol se cierran las sesiones del afectado, porque las autoridades quedan
 * cacheadas en la sesión. Un administrador degradado pierde sus privilegios en
 * la siguiente petición y uno que se autodegrada cierra la suya propia.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class CambioRolSesionesMockMvcTest {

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
	private SessionRegistry sesiones;

	@Autowired
	private UsuarioService servicio;

	@Autowired
	private UsuarioRepository repositorio;

	private MockMvc mockMvc;

	@BeforeEach
	void preparar() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		// La base en archivo persiste entre métodos: el alta ocurre una sola vez.
		if (repositorio.contarTodos() == 0) {
			servicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
		}
	}

	// ------------------------------------------------------- degradación ajena

	@Test
	@Order(1)
	void degradarAUnAdministradorConSesionActivaCierraSuSesion() throws Exception {
		long encargadoId = usuarioOpcional("encargado", Rol.ADMINISTRADOR);
		MockHttpSession sesionVictima = loginReal("encargado");
		String idSesion = sesionVictima.getId();
		mockMvc.perform(get("/").session(sesionVictima))
			.andExpect(status().isOk());

		mockMvc.perform(post("/usuarios/" + encargadoId + "/rol")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("rol", "OPERADOR"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/usuarios?aviso=rol"));

		// La aserción directa: la sesión del degradado queda marcada.
		SessionInformation informacion = sesiones.getSessionInformation(idSesion);
		assertThat(informacion).isNotNull();
		assertThat(informacion.isExpired()).isTrue();

		// Su siguiente petición vuelve al acceso, no a la pantalla.
		mockMvc.perform(get("/").session(sesionVictima))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/login?expired"));
	}

	// -------------------------------------------------------- autodegradación

	@Test
	@Order(2)
	void unAdministradorQueSeAutodegradaCierraSuPropiaSesion() throws Exception {
		long autoId = usuarioOpcional("autogestion", Rol.ADMINISTRADOR);
		MockHttpSession sesionPropia = loginReal("autogestion");
		String idSesion = sesionPropia.getId();

		// La petición en curso termina con normalidad...
		mockMvc.perform(post("/usuarios/" + autoId + "/rol")
				.session(sesionPropia)
				.with(csrf())
				.param("rol", "OPERADOR"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/usuarios?aviso=rol"));

		// ...y la propia sesión queda vencida para la siguiente.
		SessionInformation informacion = sesiones.getSessionInformation(idSesion);
		assertThat(informacion).isNotNull();
		assertThat(informacion.isExpired()).isTrue();

		mockMvc.perform(get("/usuarios").session(sesionPropia))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/login*"));
	}

	// --------------------------------------------------------------- auxiliares

	/** Crea el usuario una sola vez: la base en archivo persiste entre tests. */
	private long usuarioOpcional(String username, Rol rol) {
		return repositorio.porUsername(username)
			.map(u -> u.id())
			.orElseGet(() -> servicio.crear(username, CLAVE, CLAVE, username, rol,
					repositorio.porUsername("duenio").orElseThrow().id()));
	}

	/** Login real por el filtro de acceso: así la sesión se registra. */
	private MockHttpSession loginReal(String username) throws Exception {
		MvcResult acceso = mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", username)
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/"))
			.andReturn();
		MockHttpSession sesion = (MockHttpSession) acceso.getRequest().getSession(false);
		assertThat(sesion).isNotNull();
		return sesion;
	}

}
