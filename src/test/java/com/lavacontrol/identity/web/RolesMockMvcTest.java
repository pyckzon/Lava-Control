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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Spec §12 y §14: matriz de roles en MockMvc. El operador no llega a las
 * pantallas de administración, los POST exigen CSRF, el último administrador
 * recibe 409 y el reset de contraseña cierra la sesión del afectado.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RolesMockMvcTest {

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
	private UsuarioService servicio;

	@Autowired
	private UsuarioRepository repositorio;

	private long adminId;
	private long operadorId;

	@BeforeEach
	void preparar() {
		// La base en archivo persiste entre métodos: el alta ocurre una sola vez.
		if (repositorio.contarTodos() == 0) {
			adminId = servicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			operadorId = servicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR,
					adminId);
		}
		else {
			adminId = repositorio.porUsername("duenio").orElseThrow().id();
			operadorId = repositorio.porUsername("operadora.uno").orElseThrow().id();
		}
	}

	// ---------------------------------------------------------- matriz de roles

	@Test
	@Order(1)
	void operadorNoPuedeVerLaPantallaDeUsuarios() throws Exception {
		mockMvc.perform(get("/usuarios").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(2)
	void operadorNoPuedeVerLaPantallaDeAuditoria() throws Exception {
		mockMvc.perform(get("/auditoria").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(3)
	void administradorSiPuedeVerLaPantallaDeUsuarios() throws Exception {
		mockMvc.perform(get("/usuarios").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("usuarios"));
	}

	@Test
	@Order(4)
	void administradorSiPuedeVerLaPantallaDeAuditoria() throws Exception {
		mockMvc.perform(get("/auditoria").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("auditoria"));
	}

	@Test
	@Order(5)
	void anonimoEsRedirigidoAlaPaginaDeAcceso() throws Exception {
		mockMvc.perform(get("/usuarios"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/login*"));
	}

	// ------------------------------------------------------------------ CSRF

	@Test
	@Order(6)
	void postDeCambioDeRolSinCsrfResponde403() throws Exception {
		mockMvc.perform(post("/usuarios/" + operadorId + "/rol")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("rol", "SOPORTE"))
			.andExpect(status().isForbidden());

		assertThat(repositorio.porId(operadorId))
			.hasValueSatisfying(u -> assertThat(u.rol()).isEqualTo(Rol.OPERADOR));
	}

	// ----------------------------------------------------- último administrador

	@Test
	@Order(7)
	void desactivarAlUltimoAdministradorResponde409() throws Exception {
		mockMvc.perform(post("/usuarios/" + adminId + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isConflict());

		assertThat(repositorio.porId(adminId))
			.hasValueSatisfying(u -> assertThat(u.activo()).isTrue());
	}

	@Test
	@Order(8)
	void cambiarElRolAlUltimoAdministradorResponde409() throws Exception {
		mockMvc.perform(post("/usuarios/" + adminId + "/rol")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("rol", "OPERADOR"))
			.andExpect(status().isConflict());

		assertThat(repositorio.porId(adminId))
			.hasValueSatisfying(u -> assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR));
	}

	// -------------------------------------------------- reset y sesiones

	@Test
	@Order(9)
	void resetDePasswordExpiraLaSesionDelAfectado() throws Exception {
		MvcResult acceso = mockMvc.perform(post("/login")
				.with(csrf())
				.param("username", "operadora.uno")
				.param("password", CLAVE))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/"))
			.andReturn();
		MockHttpSession sesion = (MockHttpSession) acceso.getRequest().getSession(false);
		assertThat(sesion).isNotNull();
		// La sesión funciona antes del reset.
		mockMvc.perform(get("/").session(sesion))
			.andExpect(status().isOk());

		mockMvc.perform(post("/usuarios/" + operadorId + "/reset")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("password", "clave-nueva-2026")
				.param("confirmacion", "clave-nueva-2026"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/usuarios?aviso=password"));

		// La sesión anterior ya no sirve: el usuario vuelve al acceso.
		mockMvc.perform(get("/").session(sesion))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/login*"));
	}

	@Test
	@Order(10)
	void resetDePasswordInvalidoMuestraErroresSinTocarLaContrasena() throws Exception {
		String hashOriginal = repositorio.porId(operadorId).orElseThrow().passwordHash();

		mockMvc.perform(post("/usuarios/" + operadorId + "/reset")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("password", "corta")
				.param("confirmacion", "corta"))
			.andExpect(status().isOk())
			.andExpect(view().name("usuarios"));

		assertThat(repositorio.porId(operadorId))
			.hasValueSatisfying(u -> assertThat(u.passwordHash()).isEqualTo(hashOriginal));
	}

	// -------------------------------------------------------- órdenes (§12)

	@Test
	@Order(11)
	void soporteNoPuedeVerLasOrdenes() throws Exception {
		mockMvc.perform(get("/ordenes").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
		mockMvc.perform(get("/ordenes/LAV-2026-000001").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(12)
	void operadorSiPuedeEntrarALasOrdenes() throws Exception {
		// La seguridad lo deja pasar: hoy responde la pantalla de lista.
		mockMvc.perform(get("/ordenes").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/lista"));
	}

}
