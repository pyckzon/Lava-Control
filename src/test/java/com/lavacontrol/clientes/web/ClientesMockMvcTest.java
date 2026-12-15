package com.lavacontrol.clientes.web;

import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteRepository;
import com.lavacontrol.clientes.ClienteService;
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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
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
 * MockMvc de clientes (ADR-047, spec §5.5, §12 y §16.3): operador y
 * administrador entran; Soporte recibe 403; el alta se puede hacer en línea
 * desde la captura de la orden; el teléfono duplicado pide confirmación al
 * crear y al editar; la búsqueda ignora acentos y trata `%`/`_` como texto
 * literal; desactivar es solo del administrador y cada POST exige CSRF.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ClientesMockMvcTest {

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
	private ClienteService clientes;

	@Autowired
	private ClienteRepository repositorio;

	private MockMvc mockMvc;

	private long adminId;
	private long operadorId;

	@BeforeEach
	void preparar() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		if (usuarios.contarTodos() == 0) {
			adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			operadorId = usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana",
					Rol.OPERADOR, adminId);
			usuariosServicio.crear("soporte.uno", CLAVE, CLAVE, "Beto", Rol.SOPORTE, adminId);
		}
		else {
			adminId = usuarios.porUsername("duenio").orElseThrow().id();
			operadorId = usuarios.porUsername("operadora.uno").orElseThrow().id();
		}
	}

	// --------------------------------------------------------- matriz de roles

	@Test
	@Order(1)
	void soporteNoPuedeVerClientesYAnonimoVaAlAcceso() throws Exception {
		mockMvc.perform(get("/clientes").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());

		mockMvc.perform(get("/clientes"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/login*"));
	}

	@Test
	@Order(2)
	void operadorYAdministradorSiVenLaPantalla() throws Exception {
		mockMvc.perform(get("/clientes").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("clientes"))
			.andExpect(model().attributeExists("clientes", "form", "errores", "coincidencias",
					"pendiente"));

		mockMvc.perform(get("/clientes").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("clientes"));
	}

	@Test
	@Order(3)
	void elEnlaceDeClientesApareceAOperadorYAdministradorPeroNoASoporte() throws Exception {
		mockMvc.perform(get("/").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("href=\"/clientes\"")));

		mockMvc.perform(get("/").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("href=\"/clientes\"")));

		// ADR-054: Soporte ya no entra al Panel (403) y su pantalla de
		// soporte tampoco ofrece el enlace de Clientes.
		mockMvc.perform(get("/").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());

		mockMvc.perform(get("/soporte").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("href=\"/clientes\""))));
	}

	// ---------------------------------------------------------------- alta

	@Test
	@Order(4)
	void elOperadorCreaUnClienteYVaASuFicha() throws Exception {
		mockMvc.perform(post("/clientes").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("nombre", "María Fernanda")
			.param("telefono", "5551000001")
			.param("direccion", "Calle 1 #2")
			.param("notas", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/clientes/*?aviso=creado"));

		assertThat(repositorio.buscar("maria fernanda", "", 10))
			.extracting(Cliente::telefono).containsExactly("5551000001");
	}

	@Test
	@Order(5)
	void unClienteInvalidoRepintaConElErrorDelTelefono() throws Exception {
		mockMvc.perform(post("/clientes").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("nombre", "Cliente Sin Teléfono")
			.param("telefono", "123"))
			.andExpect(status().isOk())
			.andExpect(view().name("clientes"))
			.andExpect(model().attribute("errores", hasKey("telefono")));
	}

	@Test
	@Order(6)
	void unTelefonoDuplicadoPideConfirmacionYNoBloquea() throws Exception {
		clientes.crear("Pedro Ruiz", "5552000002", "", "", false, operador());

		mockMvc.perform(post("/clientes").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("nombre", "Otra Persona")
			.param("telefono", "5552000002"))
			.andExpect(status().isOk())
			.andExpect(view().name("clientes"))
			.andExpect(model().attribute("pendiente", true))
			.andExpect(content().string(containsString("Ese teléfono ya está registrado")));

		mockMvc.perform(post("/clientes").with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("nombre", "José Ruiz")
			.param("telefono", "5552000002")
			.param("confirmar", "true"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/clientes/*?aviso=creado"));

		assertThat(clientes.coincidencias("5552000002")).hasSize(2);
	}

	@Test
	@Order(7)
	void elPostSinCsrfResponde403() throws Exception {
		mockMvc.perform(post("/clientes").with(user("operadora.uno").roles("OPERADOR"))
			.param("nombre", "Sin token")
			.param("telefono", "5559000009"))
			.andExpect(status().isForbidden());
	}

	// ---------------------------------------------------------- fragmentos

	@Test
	@Order(8)
	void laBusquedaPorHtmxEncuentraSinAcentos() throws Exception {
		clientes.crear("María Soledad", "5553000003", "", "", false, operador());

		mockMvc.perform(get("/clientes/buscar").param("q", "maria")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("María Soledad")))
			.andExpect(content().string(containsString("5553000003")));
	}

	@Test
	@Order(9)
	void laSeleccionDevuelveElBloqueConElIdOculto() throws Exception {
		long id = clientes.crear("Ana Seleccionable", "5553000004", "", "", false,
				operador());

		mockMvc.perform(get("/clientes/" + id + "/seleccion")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("name=\"clienteId\"")))
			.andExpect(content().string(containsString("Ana Seleccionable")));
	}

	@Test
	@Order(10)
	void elAltaRapidaGuardaYDevuelveElClienteSeleccionado() throws Exception {
		mockMvc.perform(post("/clientes/rapido")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("nombre", "Cliente Rápido")
				.param("telefono", "5554000004"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Cliente creado y seleccionado")))
			.andExpect(content().string(containsString("name=\"clienteId\"")));

		assertThat(repositorio.buscar("cliente rapido", "", 10)).hasSize(1);
	}

	@Test
	@Order(11)
	void elAltaRapidaConTelefonoDuplicadoDevuelveLasCoincidencias() throws Exception {
		clientes.crear("Cliente Existente", "5555000005", "", "", false, operador());

		mockMvc.perform(post("/clientes/rapido")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("nombre", "Cliente Nuevo")
				.param("telefono", "5555000005"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Ese teléfono ya está registrado")))
			.andExpect(content().string(containsString("Cliente Existente")));
	}

	// -------------------------------------------------------------- ficha

	@Test
	@Order(12)
	void laFichaMuestraElClienteYPermiteEditar() throws Exception {
		long id = clientes.crear("Cliente Ficha", "5556000006", "", "", false, operador());

		mockMvc.perform(get("/clientes/" + id)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("cliente"))
			.andExpect(model().attribute("pendiente", false))
			.andExpect(model().attribute("coincidencias", empty()))
			.andExpect(content().string(containsString("Cliente Ficha")));

		mockMvc.perform(post("/clientes/" + id + "/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("nombre", "Cliente Ficha Editado")
				.param("telefono", "5556000099")
				.param("direccion", "")
				.param("notas", ""))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/clientes/" + id + "?aviso=editado"));

		assertThat(clientes.porId(id).nombre()).isEqualTo("Cliente Ficha Editado");
	}

	@Test
	@Order(13)
	void soloElAdministradorDesactivaYElOperadorRecibe403() throws Exception {
		long id = clientes.crear("Cliente Desactivable", "5557000007", "", "", false,
				operador());

		mockMvc.perform(post("/clientes/" + id + "/desactivar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf()))
			.andExpect(status().isForbidden());
		assertThat(clientes.porId(id).activo()).isTrue();

		mockMvc.perform(post("/clientes/" + id + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/clientes?aviso=desactivado"));

		assertThat(clientes.porId(id).activo()).isFalse();
	}

	@Test
	@Order(14)
	void unClienteInexistenteResponde404() throws Exception {
		mockMvc.perform(get("/clientes/999999")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/clientes/999999/editar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf())
				.param("nombre", "Nadie")
				.param("telefono", "5550000000"))
			.andExpect(status().isNotFound());

		mockMvc.perform(post("/clientes/999999/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")).with(csrf()))
			.andExpect(status().isNotFound());
	}

	@Test
	@Order(15)
	void editarHaciaUnTelefonoYaUsadoPideConfirmacionYLaFichaLoRepite() throws Exception {
		long ajeno = clientes.crear("Cliente Con Teléfono Ajeno", "5558000008", "", "", false,
				operador());
		long propio = clientes.crear("Cliente A Editar", "5558000009", "", "", false,
				operador());

		mockMvc.perform(post("/clientes/" + propio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("nombre", "Cliente A Editar")
				.param("telefono", "5558000008")
				.param("direccion", "")
				.param("notas", ""))
			.andExpect(status().isOk())
			.andExpect(view().name("cliente"))
			.andExpect(model().attribute("pendiente", true))
			.andExpect(model().attribute("coincidencias", hasSize(1)))
			.andExpect(content().string(containsString("Ese teléfono ya está registrado")))
			.andExpect(content().string(containsString("Cliente Con Teléfono Ajeno")));

		// Sin confirmación no se escribe nada.
		assertThat(clientes.porId(propio).telefonoNormalizado()).isEqualTo("5558000009");
		assertThat(clientes.porId(ajeno).telefonoNormalizado()).isEqualTo("5558000008");

		mockMvc.perform(post("/clientes/" + propio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("nombre", "Cliente A Editar")
				.param("telefono", "5558000008")
				.param("direccion", "")
				.param("notas", "")
				.param("confirmar", "true"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/clientes/" + propio + "?aviso=editado"));

		assertThat(clientes.porId(propio).telefonoNormalizado()).isEqualTo("5558000008");
	}

	@Test
	@Order(16)
	void cadaRutaDeEscrituraDeClientesRechazaElPostSinCsrf() throws Exception {
		long id = clientes.crear("Cliente Sin Token", "5558000010", "", "", false, operador());

		mockMvc.perform(post("/clientes/rapido")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("nombre", "Sin token")
				.param("telefono", "5558000011"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/clientes/" + id + "/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("nombre", "Sin token")
				.param("telefono", "5558000011"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/clientes/" + id + "/desactivar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());

		assertThat(clientes.porId(id).activo()).isTrue();
	}

	@Test
	@Order(17)
	void pulidoVisualLaPantallaDeClientesTieneUnSoloBotonPrimario() throws Exception {
		String html = mockMvc.perform(get("/clientes")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Solo «Guardar cliente» es primario; «Buscar» pasó a secundario.
		assertThat(html.split("class=\"primario\"", -1).length - 1).isEqualTo(1);
		assertThat(html.split("aria-current=\"page\"", -1).length - 1).isEqualTo(1);
		assertThat(html).contains("class=\"secundario\">Buscar",
				"Saltar al contenido", "tabla-scroll");

		// M2: la ficha /clientes/{id} también marca una sola vez y su
		// primario único es «Guardar cambios».
		long id = clientes.crear("Cliente Ficha Pulido", "5558000099", "", "", false, operador());
		String ficha = mockMvc.perform(get("/clientes/" + id)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(ficha.split("aria-current=\"page\"", -1).length - 1).isEqualTo(1);
		assertThat(ficha.split("class=\"primario\"", -1).length - 1).isEqualTo(1);
	}

	private com.lavacontrol.identity.Usuario operador() {
		return usuarios.porId(operadorId).orElseThrow();
	}

}
