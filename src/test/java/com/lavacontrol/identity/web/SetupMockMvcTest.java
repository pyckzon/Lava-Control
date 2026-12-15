package com.lavacontrol.identity.web;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.negocio.NegocioRepository;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Spec §6 y §14, ADR-045 y ADR-054: {@code /setup} captura la identidad del
 * negocio y crea el primer administrador en una sola petición atómica. El
 * formulario precarga el usuario {@code admin} (sugerencia, no cuenta
 * creada) y la contraseña del administrador pide 8 caracteres exactos en el
 * caso límite. Los errores de los dos bloques se pintan juntos y no se
 * escribe nada; la carrera entre dos POST la gana uno con 302 y la otra
 * recibe 409; con usuarios ya creados la ruta responde 404. La base es
 * SQLite en archivo, nunca {@code :memory:}.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SetupMockMvcTest {

	/** Mínimo exacto del rol Administrador (8, ADR-054). */
	private static final String CLAVE = "clave8ch";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private WebApplicationContext contexto;

	@Autowired
	private UsuarioRepository repositorio;

	@Autowired
	private NegocioRepository negocios;

	@Autowired
	private AuditoriaRepository auditoria;

	private MockMvc mockMvc;

	@BeforeEach
	void prepararMockMvc() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
	}

	@Test
	@Order(1)
	void getSetupSinUsuariosRespondeFormularioYPrecargaElUsuarioAdmin() throws Exception {
		assertThat(repositorio.contarTodos()).isZero();

		mockMvc.perform(get("/setup")).andExpect(status().isOk())
			.andExpect(view().name("setup"))
			.andExpect(model().attributeExists("form"))
			.andExpect(model().attributeExists("errores"))
			.andExpect(model().attribute("form",
					hasProperty("username", is(SetupController.USUARIO_PRECARGADO))));
	}

	@Test
	@Order(2)
	void postSetupConContrasenaDeSieteCaracteresNoCreaNada() throws Exception {
		// Límite: el administrador pide 8 (ADR-054); con 7 no se escribe nada,
		// ni el usuario ni el negocio.
		mockMvc.perform(post("/setup").with(csrf()).param("nombreNegocio", "Lava Limpia")
			.param("direccion", "Calle 1 #2").param("telefono", "5550102030")
			.param("lema", "").param("username", "duenio").param("password", "clave8a")
			.param("confirmacion", "clave8a").param("nombre", "Dueño"))
			.andExpect(status().isOk())
			.andExpect(view().name("setup"))
			.andExpect(model().attribute("errores",
					hasEntry("password", "La contraseña debe tener al menos 8 caracteres.")));

		assertThat(repositorio.contarTodos()).isZero();
		assertThat(negocios.actual()).isEmpty();
	}

	@Test
	@Order(3)
	void postSetupInvalidoDeLosDosBloquesPintaErroresSinEscribirNada() throws Exception {
		// Teléfono de 6 caracteres (límite inferior inválido) y usuario con
		// mayúscula: los errores de ambos bloques deben aparecer juntos.
		mockMvc.perform(post("/setup").with(csrf()).param("nombreNegocio", "Lava Limpia")
			.param("direccion", "Calle 1 #2").param("telefono", "123456")
			.param("lema", "").param("username", "Admin").param("password", CLAVE)
			.param("confirmacion", CLAVE).param("nombre", "Dueño"))
			.andExpect(status().isOk())
			.andExpect(view().name("setup"))
			.andExpect(model().attribute("errores", hasKey("telefono")))
			.andExpect(model().attribute("errores", hasKey("username")));

		// Nada se escribió: ni el administrador ni el negocio.
		assertThat(repositorio.contarTodos()).isZero();
		assertThat(negocios.actual()).isEmpty();
	}

	@Test
	@Order(4)
	void postSetupSinCsrfResponde403SinEscribirNada() throws Exception {
		mockMvc.perform(post("/setup").param("nombreNegocio", "Lava Limpia")
			.param("direccion", "Calle 1 #2").param("telefono", "5550102030")
			.param("lema", "").param("username", "duenio").param("password", CLAVE)
			.param("confirmacion", CLAVE).param("nombre", "Dueño"))
			.andExpect(status().isForbidden());

		assertThat(repositorio.contarTodos()).isZero();
		assertThat(negocios.actual()).isEmpty();
	}

	@Test
	@Order(5)
	void carreraDeDosPostesGanaUnoCon302YLaOtraRecibe409() throws Exception {
		assertThat(repositorio.contarTodos()).isZero();
		assertThat(negocios.actual()).isEmpty();

		CyclicBarrier barrera = new CyclicBarrier(2);
		Callable<MvcResult> peticion = () -> {
			barrera.await(10, TimeUnit.SECONDS);
			return mockMvc.perform(post("/setup").with(csrf())
				.param("nombreNegocio", "Lava Limpia").param("direccion", "Calle 1 #2")
				.param("telefono", "5550102030").param("lema", "Tu ropa impecable")
				.param("username", "duenio").param("password", CLAVE)
				.param("confirmacion", CLAVE).param("nombre", "Dueño")).andReturn();
		};

		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Future<MvcResult> primero = pool.submit(peticion);
			Future<MvcResult> segundo = pool.submit(peticion);
			MvcResult r1 = primero.get(30, TimeUnit.SECONDS);
			MvcResult r2 = segundo.get(30, TimeUnit.SECONDS);

			List<Integer> estados = List.of(r1.getResponse().getStatus(),
					r2.getResponse().getStatus());
			assertThat(estados).containsExactlyInAnyOrder(302, 409);

			// El ganador fue a la pantalla de acceso con el aviso de setup.
			MvcResult ganador = r1.getResponse().getStatus() == 302 ? r1 : r2;
			assertThat(ganador.getResponse().getRedirectedUrl())
				.isEqualTo("/login?setup=ok");
		}
		finally {
			pool.shutdownNow();
		}

		// Resultado final: un solo administrador, la fila de negocio y un
		// único evento SETUP_ADMIN (el intento perdedor no dejó rastro).
		assertThat(repositorio.contarTodos()).isOne();
		assertThat(negocios.actual()).hasValueSatisfying(d -> {
			assertThat(d.nombre()).isEqualTo("Lava Limpia");
			assertThat(d.telefono()).isEqualTo("5550102030");
			assertThat(d.lema()).isEqualTo("Tu ropa impecable");
		});
		assertThat(auditoria.contar("USUARIO", "SETUP_ADMIN", null, null, null)).isOne();
		assertThat(repositorio.porUsername("duenio"))
			.hasValueSatisfying(u -> assertThat(u.rol().name()).isEqualTo("ADMINISTRADOR"));
	}

	@Test
	@Order(6)
	void getSetupConUsuariosResponde404() throws Exception {
		mockMvc.perform(get("/setup")).andExpect(status().isNotFound());
	}

	@Test
	@Order(7)
	void postSetupConUsuariosResponde404() throws Exception {
		mockMvc.perform(post("/setup").with(csrf()).param("nombreNegocio", "Otro")
			.param("direccion", "Calle 9 #9").param("telefono", "5550102030")
			.param("lema", "").param("username", "otro.duenio").param("password", CLAVE)
			.param("confirmacion", CLAVE).param("nombre", "Otro"))
			.andExpect(status().isNotFound());

		assertThat(repositorio.contarTodos()).isOne();
	}

	@Test
	@Order(0)
	void postSetupConTelefonoDeOnceODConEspaciosNoEscribeNada() throws Exception {
		// ADR-058: el teléfono del negocio es exactamente 10 dígitos; ni 11
		// ni con espacios, y en ninguno de los dos casos se escribe nada.
		// Corre antes de cualquier setup válido, cuando aún no hay usuarios.
		for (String invalido : new String[] { "55512345678", "555 010 2030" }) {
			mockMvc.perform(post("/setup").with(csrf()).param("nombreNegocio", "Lava Limpia")
				.param("direccion", "Calle 1 #2").param("telefono", invalido)
				.param("lema", "").param("username", "duenio").param("password", CLAVE)
				.param("confirmacion", CLAVE).param("nombre", "Dueño"))
				.andExpect(status().isOk())
				.andExpect(view().name("setup"))
				.andExpect(model().attribute("errores", hasKey("telefono")));
		}

		assertThat(repositorio.contarTodos()).isZero();
		assertThat(negocios.actual()).isEmpty();
	}

}
