package com.lavacontrol.identity.web;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.order.EstadoOrden;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.Reloj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Panel del día con conteos y alertas (Tanda B): tarjetas de hoy por
 * estado y alertas clicables por rol —la cola de autorizaciones solo se
 * enlaza al administrador; el operador ve el aviso sin enlace a esa ruta—.
 * Reloj congelado en la fecha del negocio para conteos deterministas.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PanelMockMvcTest {

	private static final String CLAVE = "clave-segura-12";

	/** 10:00 en America/Mexico_City del 15/06/2026. */
	private static final Instant AHORA = Instant.parse("2026-06-15T16:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@MockitoBean
	private Reloj reloj;

	@Autowired
	private WebApplicationContext contexto;

	@Autowired
	private OrdenService ordenes;

	@Autowired
	private CatalogoService catalogo;

	@Autowired
	private ClienteService clientes;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private UsuarioService usuariosServicio;

	@Autowired
	private JdbcClient jdbc;

	private MockMvc mockMvc;

	private long clienteId;

	@BeforeEach
	void preparar() {
		when(reloj.ahora()).thenReturn(AHORA);
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		if (usuarios.contarTodos() == 0) {
			long adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR, adminId);
			usuariosServicio.crear("soporte.uno", CLAVE, CLAVE, "Sofi", Rol.SOPORTE, adminId);
		}
		if (clientes.coincidencias("5551234567").isEmpty()) {
			clienteId = clientes.crear("Cliente de Prueba", "5551234567", "", "", false,
					operador());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	@Test
	@Order(1)
	void losConteosDeHoyYLasAlertasSeMuestranSegunElRol() throws Exception {
		// Hoy: 1 recibida, 1 en proceso, 1 lista, 1 con costura y 1 secado.
		crearOrdenBasica();
		String enProceso = crearOrdenBasica();
		String lista = crearOrdenBasica();
		crearOrdenConCostura();
		crearOrdenConSecadoPendiente();
		ordenes.cambiarEstado(enProceso, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(lista, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(lista, EstadoOrden.LISTA, null, operador());

		var resultado = mockMvc.perform(get("/")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("15/06/2026")))
			.andReturn();
		OrdenService.ConteosPanel conteos = (OrdenService.ConteosPanel) resultado
			.getModelAndView().getModel().get("conteos");
		assertThat(conteos.ordenesHoy()).isEqualTo(5);
		assertThat(conteos.recibidasHoy()).isEqualTo(3);
		assertThat(conteos.enProcesoHoy()).isEqualTo(1);
		assertThat(conteos.listasHoy()).isEqualTo(1);
		assertThat(conteos.costurasPorAutorizar()).isEqualTo(1);
		assertThat(conteos.secadosPorPesar()).isEqualTo(1);

		String admin = resultado.getResponse().getContentAsString();
		// La cola de autorizaciones se enlaza para el administrador.
		assertThat(admin).contains("tarjeta-alerta", "1 costura por autorizar",
				"href=\"/autorizaciones\"", "1 secado por pesar",
				"href=\"/ordenes?secadoPendiente=true\"");
		// «Nueva orden» es el único primario sólido del Panel.
		assertThat(admin.split("class=\"primario\"", -1).length - 1).isEqualTo(1);

		String operadora = mockMvc.perform(get("/")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(operadora).contains("1 costura por autorizar", "1 secado por pesar");
		assertThat(operadora).doesNotContain("href=\"/autorizaciones\"");
	}

	@Test
	@Order(2)
	void elTicketFallidoApareceComoAlertaConEnlaceAlDetalle() throws Exception {
		String folio = crearOrdenBasica();
		jdbc.sql("""
				UPDATE ticket_impresion SET estado = 'FALLIDO'
				WHERE id = (SELECT MAX(id) FROM ticket_impresion WHERE orden_id =
				    (SELECT id FROM orden WHERE folio = :folio))
				""")
			.param("folio", folio)
			.update();

		String html = mockMvc.perform(get("/")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(html).contains("1 tickets fallidos o desactualizados",
				"href=\"/ordenes/" + folio + "\"");
	}

	@Test
	@Order(4)
	void unSecadoCanceladoNoInflaLaAlertaDelPanel() throws Exception {
		// L2: solo cuentan secados por pesar en órdenes vivas.
		String folio = crearOrdenConSecadoPendiente();
		assertThat(conteos()).isEqualTo(2);

		ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "motivo de prueba",
				usuarios.porUsername("duenio").orElseThrow());
		assertThat(conteos()).isEqualTo(1);
	}

	private int conteos() throws Exception {
		var resultado = mockMvc.perform(get("/")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn();
		return ((OrdenService.ConteosPanel) resultado.getModelAndView()
			.getModel().get("conteos")).secadosPorPesar();
	}

	@Test
	@Order(3)
	void soporteNoEntraAlPanel() throws Exception {
		mockMvc.perform(get("/").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
	}

	private String crearOrdenBasica() {
		Servicio lavado = servicio("LAVADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
						6200, 2, "Lavado de ropa 6.2 kg")),
				null, null, operador());
	}

	private String crearOrdenConCostura() {
		Servicio costura = servicio("COSTURA");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Ajuste de falda",
						null, 15000)),
				null, null, operador());
	}

	private String crearOrdenConSecadoPendiente() {
		Servicio secado = servicio("SECADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(secado.id(), variante(secado, "Normal").id(), 1, 0,
						1, "Secado (por pesar en seco)", null, 0, true)),
				null, null, operador());
	}

	private Servicio servicio(String codigo) {
		return catalogo.todos().stream()
			.filter(s -> s.codigo().equals(codigo))
			.findFirst()
			.orElseThrow();
	}

	private static VarianteServicio variante(Servicio servicio, String nombre) {
		return servicio.variantes().stream()
			.filter(v -> v.nombre().equals(nombre))
			.findFirst()
			.orElseThrow();
	}

	private Usuario operador() {
		return usuarios.porUsername("operadora.uno").orElseThrow();
	}

}
