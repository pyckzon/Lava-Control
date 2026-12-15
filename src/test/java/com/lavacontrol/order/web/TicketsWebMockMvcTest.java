package com.lavacontrol.order.web;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.ticket.ColaImpresion;
import com.lavacontrol.ticket.EstadoTrabajo;
import com.lavacontrol.ticket.TicketCopy;
import com.lavacontrol.ticket.TrabajoImpresion;
import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tickets en la web de órdenes (spec §11.4, §14 y §16.3): el detalle muestra
 * el estado de cada copia con su botón «Reimprimir», el operador y el
 * administrador reimprimen, Soporte recibe 403 por el matcher de
 * {@code /ordenes/**}, sin CSRF hay 403 y sin copia elegible la regla
 * responde 422 con el motivo. Adaptador falso: ninguna prueba toca una
 * impresora física.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TicketsWebMockMvcTest {

	private static final String CLAVE = "clave-segura-12";

	/** 10:00 en America/Mexico_City. */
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
	private ColaImpresion cola;

	@Autowired
	private CatalogoService catalogo;

	@Autowired
	private ClienteService clientes;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private UsuarioService usuariosServicio;

	@Autowired
	private AuditoriaRepository auditoria;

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
			usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR,
					usuarios.porUsername("duenio").orElseThrow().id());
			usuariosServicio.crear("soporte.uno", CLAVE, CLAVE, "Sofi", Rol.SOPORTE,
					usuarios.porUsername("duenio").orElseThrow().id());
		}
		if (clientes.coincidencias("5551234567").isEmpty()) {
			clienteId = clientes.crear("Cliente de Prueba", "5551234567", "", "", false,
					usuarios.porUsername("operadora.uno").orElseThrow());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	// ------------------------------------------------------------- detalle

	@Test
	@Order(1)
	void elDetalleMuestraElEstadoDeLasTresCopiasYElBotonDeReimpresion() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("<h2>Tickets</h2>")))
			.andExpect(content().string(containsString("Cliente")))
			.andExpect(content().string(containsString("Control")))
			.andExpect(content().string(containsString("Canasta")))
			.andExpect(content().string(containsString("Impreso")))
			.andExpect(content().string(containsString("Reimprimir")))
			// Lenguaje llano (Fase 1.1): ningún enum crudo como texto visible.
			.andExpect(content().string(not(containsString(">CLIENTE<"))))
			.andExpect(content().string(not(containsString(">CONTROL<"))))
			.andExpect(content().string(not(containsString(">CANASTA<"))))
			.andExpect(content().string(not(containsString(">IMPRESO<"))));

		// El aviso de reimpresión también se pinta en el detalle.
		mockMvc.perform(get("/ordenes/" + folio + "?aviso=reimpresion")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("La reimpresión se envió")));
	}

	@Test
	@Order(2)
	void unaOrdenConCosturaSinTicketsNoMuestraLaSeccion() throws Exception {
		Servicio costura = servicio("COSTURA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de falda", null,
						15000)),
				null, null, operador());

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("<h2>Tickets</h2>"))));
	}

	// ---------------------------------------------------------- reimpresión

	@Test
	@Order(3)
	void elOperadorPuedeReimprimirYElTrabajoQuedaNuevo() throws Exception {
		String folio = crearOrdenBasica();
		long reimpresosAntes = auditoria.contar("TICKET", "TICKET_REIMPRESO", null, null, null);

		mockMvc.perform(post("/ordenes/" + folio + "/tickets/CLIENTE/reimprimir")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=reimpresion"));

		List<TrabajoImpresion> trabajos = trabajosDe(folio);
		assertThat(trabajos).hasSize(4);
		assertThat(trabajos.get(3).copia()).isEqualTo(TicketCopy.CLIENTE);
		assertThat(trabajos.get(3).esOriginal()).isFalse();
		assertThat(trabajos.get(3).reimpresionDe()).isEqualTo(trabajos.get(0).id());
		assertThat(trabajos.get(3).estado()).isEqualTo(EstadoTrabajo.IMPRESO);
		assertThat(auditoria.contar("TICKET", "TICKET_REIMPRESO", null, null, null))
			.isEqualTo(reimpresosAntes + 1);
	}

	@Test
	@Order(4)
	void elAdministradorTambienPuedeReimprimir() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(post("/ordenes/" + folio + "/tickets/CONTROL/reimprimir")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=reimpresion"));

		assertThat(trabajosDe(folio)).hasSize(4);
	}

	@Test
	@Order(5)
	void soporteNoVeLosTicketsNiPuedeReimprimir() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(get("/ordenes/" + folio).with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/ordenes/" + folio + "/tickets/CLIENTE/reimprimir")
				.with(user("soporte.uno").roles("SOPORTE"))
				.with(csrf()))
			.andExpect(status().isForbidden());

		assertThat(trabajosDe(folio)).hasSize(3);
	}

	@Test
	@Order(6)
	void reimprimirSinCsrfResponde403() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(post("/ordenes/" + folio + "/tickets/CLIENTE/reimprimir")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());

		assertThat(trabajosDe(folio)).hasSize(3);
	}

	@Test
	@Order(7)
	void reimprimirSinCopiaElegibleResponde422ConElMotivo() throws Exception {
		String folio = crearOrdenBasica();
		// El último trabajo de CLIENTE sigue en cola: nunca se duplica.
		jdbc.sql("""
				UPDATE ticket_impresion SET estado = 'EN_PROCESO'
				WHERE id = (SELECT MIN(id) FROM ticket_impresion
				            WHERE orden_id = (SELECT id FROM orden WHERE folio = :folio)
				            AND copia = 'CLIENTE')
				""")
			.param("folio", folio)
			.update();

		mockMvc.perform(post("/ordenes/" + folio + "/tickets/CLIENTE/reimprimir")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("no se puede reimprimir ahora")));

		assertThat(trabajosDe(folio)).hasSize(3);
	}

	// ------------------------------------------ aviso de cambio (ADR-056)

	@Test
	@Order(8)
	void elDetalleAvisaQueLaOrdenCambioDespuesDeImprimir() throws Exception {
		String folio = crearOrdenBasica();

		// Recién creada: se imprimió al mismo tiempo, no hay aviso.
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString(
					"La orden cambió después de imprimir"))));

		// Pasa el tiempo y la orden se modifica: el papel ya no coincide.
		when(reloj.ahora()).thenReturn(AHORA.plusSeconds(60));
		Servicio lavado = servicio("LAVADO");
		com.lavacontrol.catalogo.VarianteServicio normal = lavado.variantes().stream()
			.filter(variante -> variante.nombre().equals("Normal"))
			.findFirst()
			.orElseThrow();
		ordenes.editar(folio,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6000, 2,
						"Lavado de 6 kg")),
				operador());

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(
					"La orden cambió después de imprimir. Reimprima los tickets.")));

		// Reimprimir vuelve a sincronizar el papel con la orden.
		mockMvc.perform(post("/ordenes/" + folio + "/tickets/CLIENTE/reimprimir")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString(
					"La orden cambió después de imprimir"))));
	}

	@Test
	@Order(9)
	void tandaBLaReimpresionCompletaCreaSoloLasElegiblesYAudita() throws Exception {
		String folio = crearOrdenBasica();
		long reimpresosAntes = auditoria.contar("TICKET", "TICKET_REIMPRESO", null, null, null);

		// El detalle ofrece la reimpresión completa además de la por copia.
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Reimprimir tickets")));

		mockMvc.perform(post("/ordenes/" + folio + "/tickets/reimprimir-todos")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=reimpresionTotal&n=3"));

		// Tres reimpresiones nuevas (una por copia), originales intactos.
		List<com.lavacontrol.ticket.TrabajoImpresion> trabajos = trabajosDe(folio);
		assertThat(trabajos).hasSize(6);
		assertThat(trabajos.subList(3, 6)).allSatisfy(t -> {
			assertThat(t.reimpresionDe()).isNotNull();
			assertThat(t.estado()).isEqualTo(EstadoTrabajo.IMPRESO);
		});
		assertThat(auditoria.contar("TICKET", "TICKET_REIMPRESO", null, null, null))
			.isEqualTo(reimpresosAntes + 3);

		// El detalle avisa el resultado de la reimpresión completa.
		mockMvc.perform(get("/ordenes/" + folio + "?aviso=reimpresionTotal&n=3")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Se reimprimieron 3 copia(s)")));

		// Sin elegibles (costura sin tickets): mensaje claro, cero trabajos.
		Servicio costura = servicio("COSTURA");
		String sinTickets = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Ajuste de falda", null,
						15000)),
				null, null, operador());
		mockMvc.perform(post("/ordenes/" + sinTickets + "/tickets/reimprimir-todos")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern(
					"/ordenes/" + sinTickets + "?aviso=reimpresionTotal&n=0"));
		assertThat(trabajosDe(sinTickets)).isEmpty();
		mockMvc.perform(get("/ordenes/" + sinTickets + "?aviso=reimpresionTotal&n=0")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("No había tickets para reimprimir.")));
	}

	// --------------------------------------------------------------- apoyo

	private String crearOrdenBasica() {
		Servicio lavado = servicio("LAVADO");
		com.lavacontrol.catalogo.VarianteServicio normal = lavado.variantes().stream()
			.filter(variante -> variante.nombre().equals("Normal"))
			.findFirst()
			.orElseThrow();
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 2,
						"Lavado 6.2 kg")),
				null, null, operador());
	}

	private List<TrabajoImpresion> trabajosDe(String folio) {
		long ordenId = jdbc.sql("SELECT id FROM orden WHERE folio = :folio")
			.param("folio", folio)
			.query(Long.class)
			.single();
		return cola.trabajosDe(ordenId);
	}

	private Servicio servicio(String codigo) {
		return catalogo.todos().stream()
			.filter(servicio -> servicio.codigo().equals(codigo))
			.findFirst()
			.orElseThrow();
	}

	private com.lavacontrol.identity.Usuario operador() {
		return usuarios.porUsername("operadora.uno").orElseThrow();
	}

}
