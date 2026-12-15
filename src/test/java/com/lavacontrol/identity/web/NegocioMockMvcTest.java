package com.lavacontrol.identity.web;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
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
 * Spec §12 y §14, ADR-045: {@code /negocio} es de administrador (GET y POST
 * dan 403 a operador y soporte), guarda con redirección de aviso y audita
 * {@code NEGOCIO_EDITADO} con el antes y el después. El enlace del menú solo
 * aparece para el administrador. La base es SQLite en archivo.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NegocioMockMvcTest {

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
	private UsuarioService servicio;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private NegocioRepository negocios;

	@Autowired
	private AuditoriaRepository auditoria;

	@Autowired
	private AuditoriaService cadena;

	private MockMvc mockMvc;

	private long adminId;

	@BeforeEach
	void preparar() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		// La base en archivo persiste entre métodos: el alta ocurre una sola vez.
		if (usuarios.contarTodos() == 0) {
			adminId = servicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			servicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR, adminId);
			servicio.crear("soporte.uno", CLAVE, CLAVE, "Beto", Rol.SOPORTE, adminId);
		}
		else {
			adminId = usuarios.porUsername("duenio").orElseThrow().id();
		}
	}

	// --------------------------------------------------------- matriz de roles

	@Test
	@Order(1)
	void operadorNoPuedeVerLaPantallaDeNegocio() throws Exception {
		mockMvc.perform(get("/negocio").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(2)
	void soporteNoPuedeVerLaPantallaDeNegocio() throws Exception {
		mockMvc.perform(get("/negocio").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(3)
	void anonimoEsRedirigidoAlaPaginaDeAcceso() throws Exception {
		mockMvc.perform(get("/negocio"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/login*"));
	}

	@Test
	@Order(4)
	void administradorSiPuedeVerLaPantallaDeNegocio() throws Exception {
		mockMvc.perform(get("/negocio").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("negocio"))
			.andExpect(model().attributeExists("form"))
			.andExpect(model().attributeExists("errores"));
	}

	@Test
	@Order(5)
	void elEnlaceDeNegocioDelMenuSoloApareceParaElAdministrador() throws Exception {
		mockMvc.perform(get("/").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("href=\"/negocio\"")));

		mockMvc.perform(get("/").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("href=\"/negocio\""))));
	}

	// ------------------------------------------------------------ escritura

	@Test
	@Order(6)
	void postDeNegocioValidoRedirigeConAvisoYAuditaElAntesYElDespues() throws Exception {
		mockMvc.perform(post("/negocio").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf()).param("nombreNegocio", "Lava Limpia")
			.param("direccion", "Calle 1 #2").param("telefono", "5550102030")
			.param("lema", "Tu ropa impecable"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/negocio?aviso=editado"));

		assertThat(negocios.actual()).contains(new com.lavacontrol.negocio.DatosNegocio(
				"Lava Limpia", "Calle 1 #2", "5550102030", "Tu ropa impecable"));

		// Segunda edición: ahora el antes debe reflejar la primera.
		mockMvc.perform(post("/negocio").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf()).param("nombreNegocio", "Lava Nueva")
			.param("direccion", "Calle 2 #3").param("telefono", "5550109999")
			.param("lema", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/negocio?aviso=editado"));

		assertThat(negocios.actual()).contains(new com.lavacontrol.negocio.DatosNegocio(
				"Lava Nueva", "Calle 2 #3", "5550109999", ""));

		List<EventoAuditoria> ediciones = eventosDeNegocio();
		assertThat(ediciones).hasSize(2);
		assertThat(ediciones.get(0).antes()).isNull();
		assertThat(ediciones.get(0).despues()).contains("\"nombre\":\"Lava Limpia\"");
		assertThat(ediciones.get(1).antes()).contains("\"nombre\":\"Lava Limpia\"");
		assertThat(ediciones.get(1).despues()).contains("\"nombre\":\"Lava Nueva\"");
		assertThat(ediciones).allSatisfy(evento -> {
			assertThat(evento.entidad()).isEqualTo("NEGOCIO");
			assertThat(evento.entidadId()).isEqualTo("1");
			assertThat(evento.actorId()).isEqualTo(adminId);
		});

		// La cadena de auditoría sigue íntegra tras las ediciones.
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(7)
	void postDeNegocioInvalidoMuestraErroresSinCambiarNiAuditar() throws Exception {
		var antesDeEditar = negocios.actual();
		int edicionesAntes = eventosDeNegocio().size();

		// Teléfono de 5 caracteres: límite inferior inválido.
		mockMvc.perform(post("/negocio").with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf()).param("nombreNegocio", "Lava Cualquiera")
			.param("direccion", "Calle 9 #9").param("telefono", "12345")
			.param("lema", ""))
			.andExpect(status().isOk())
			.andExpect(view().name("negocio"))
			.andExpect(model().attribute("errores", hasKey("telefono")));

		assertThat(negocios.actual()).isEqualTo(antesDeEditar);
		assertThat(eventosDeNegocio()).hasSize(edicionesAntes);
	}

	@Test
	@Order(8)
	void postDeNegocioComoOperadorResponde403SinEscribir() throws Exception {
		mockMvc.perform(post("/negocio").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf()).param("nombreNegocio", "Hackeada")
			.param("direccion", "Calle 6 #6").param("telefono", "5550102030")
			.param("lema", ""))
			.andExpect(status().isForbidden());

		assertThat(negocios.actual()).hasValueSatisfying(
				d -> assertThat(d.nombre()).isEqualTo("Lava Nueva"));
	}

	@Test
	@Order(9)
	void postDeNegocioSinCsrfResponde403() throws Exception {
		mockMvc.perform(post("/negocio").with(user("duenio").roles("ADMINISTRADOR"))
			.param("nombreNegocio", "Lava Limpia").param("direccion", "Calle 1 #2")
			.param("telefono", "5550102030").param("lema", ""))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(10)
	void postDeNegocioConTelefonoDeOnceODConGuionesMuestraElErrorSinCambiar() throws Exception {
		// ADR-058: exactamente 10 dígitos; el error va junto al campo y la
		// fila del negocio no cambia.
		var antes = negocios.actual();
		int edicionesAntes = eventosDeNegocio().size();

		for (String invalido : new String[] { "55512345678", "555-010-2030" }) {
			mockMvc.perform(post("/negocio").with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()).param("nombreNegocio", "Lava Limpia")
				.param("direccion", "Calle 1 #2").param("telefono", invalido)
				.param("lema", ""))
				.andExpect(status().isOk())
				.andExpect(view().name("negocio"))
				.andExpect(model().attribute("errores", hasKey("telefono")));
		}

		assertThat(negocios.actual()).isEqualTo(antes);
		assertThat(eventosDeNegocio()).hasSize(edicionesAntes);
	}

	// ----------------------------------------------------------------- apoyo

	private List<EventoAuditoria> eventosDeNegocio() {
		return auditoria.todasPorOrdenDeId().stream()
			.filter(evento -> "NEGOCIO_EDITADO".equals(evento.accion()))
			.toList();
	}

}
