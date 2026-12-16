package com.lavacontrol.order.web;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.catalogo.AltaServicio;
import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.order.EstadoOrden;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.Orden;
import com.lavacontrol.order.OrdenCalculada;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.Dinero;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Web de órdenes con MockMvc (spec §14, §16.3 y §16.5): la captura en una
 * sola página con cliente y líneas en línea (ADR-047), el total recalculado
 * en servidor, los 422 de regla sin crear nada, la búsqueda con filtros, el
 * detalle con las acciones de §9 y la matriz de roles —Soporte fuera, CSRF en
 * cada POST, operador sin cancelar ni reprocesar—. El reloj está congelado
 * para que la fecha del filtro sea determinista.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class OrdenesWebMockMvcTest {

	private static final String CLAVE = "clave-segura-12";

	/** 10:00 en America/Mexico_City: el día del filtro de la lista. */
	private static final Instant AHORA = Instant.parse("2026-06-15T16:00:00Z");

	/** Campos ocultos que la fila renderiza y «Guardar» reenvía, en orden. */
	private static final String[] CAMPOS_LINEA = { "servicioId", "varianteId", "cantidad",
			"pesoGramos", "cargas", "montoCentavos", "descripcion" };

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
	private AuditoriaRepository auditoria;

	@Autowired
	private AuditoriaService cadena;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private com.lavacontrol.ticket.TicketDocuments documentosTicket;

	private MockMvc mockMvc;

	private long adminId;
	private long operadorId;
	private long clienteId;

	@BeforeEach
	void preparar() {
		mockMvc = MockMvcBuilders.webAppContextSetup(contexto)
			.apply(SecurityMockMvcConfigurers.springSecurity())
			.build();
		when(reloj.ahora()).thenReturn(AHORA);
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
		if (clientes.coincidencias("5551234567").isEmpty()) {
			clienteId = clientes.crear("Cliente de Prueba", "5551234567", "", "", false,
					operador());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	// --------------------------------------------------------- matriz de roles

	@Test
	@Order(1)
	void soporteNoEntraALasPantallasNiALosPostDeOrdenes() throws Exception {
		mockMvc.perform(get("/ordenes/nueva").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
		mockMvc.perform(get("/ordenes").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
		mockMvc.perform(get("/ordenes/LAV-2026-000001").with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/nueva").with(user("soporte.uno").roles("SOPORTE"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId)))
			.andExpect(status().isForbidden());
	}

	@Test
	@Order(2)
	void operadorYAdministradorAbrenLasPantallas() throws Exception {
		mockMvc.perform(get("/ordenes/nueva").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("Nueva orden")))
			.andExpect(content().string(containsString("id=\"buscar-cliente\"")))
			.andExpect(content().string(containsString("autofocus")))
			.andExpect(content().string(containsString("Crear cliente nuevo")))
			.andExpect(content().string(containsString("Guardar orden")))
			.andExpect(content().string(containsString("IVA incluido 16%")));

		mockMvc.perform(get("/ordenes").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/lista"));

		String folio = crearOrdenBasica();
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/detalle"))
			.andExpect(content().string(containsString(folio)))
			.andExpect(content().string(containsString("Cliente de Prueba")));
	}

	@Test
	@Order(3)
	void losPostDeOrdenesExigenCsrf() throws Exception {
		mockMvc.perform(post("/ordenes/nueva").with(user("operadora.uno").roles("OPERADOR"))
				.param("clienteId", String.valueOf(clienteId)))
			.andExpect(status().isForbidden());

		String folio = crearOrdenBasica();
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());

		// Cada mutación de este controlador, sin token.
		mockMvc.perform(post("/ordenes/vista-previa")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("lineas[0].servicioId", String.valueOf(servicio("LAVADO").id()))
				.param("lineas[0].pesoGramos", "6.2"))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/lista")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/reproceso")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/cancelar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("motivo", "Motivo"))
			.andExpect(status().isForbidden());
	}

	// -------------------------------------------------------------- captura

	@Test
	@Order(4)
	void losBotonesSeDerivanDelCatalogoYLaNotaNaceVacia() throws Exception {
		String html = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/nueva"))
			// Columnas exactas de la nota física y su texto legal (ADR-055).
			.andExpect(content().string(containsString(">Cant.</th>")))
			.andExpect(content().string(containsString(">Descripción</th>")))
			.andExpect(content().string(containsString(">P. Unit</th>")))
			.andExpect(content().string(containsString(">Importe</th>")))
			.andExpect(content().string(containsString(
					"15 días después de la fecha de entrega")))
			.andExpect(content().string(containsString("<strong>Total</strong>")))
			.andExpect(content().string(containsString("IVA incluido 16%")))
			.andReturn().getResponse().getContentAsString();

		// La nota nace vacía: nada de matriz precargada (ADR-055); el nivel 1
		// son los grupos derivados del catálogo vendible.
		assertThat(contar(html, "lineas[")).isZero();
		assertThat(html).contains(">Lavado</button>", ">Planchado</button>",
				">Secado</button>", ">Costura</button>", ">Otros servicios</button>",
				">+ Servicio a Domicilio</button>");

		// Nivel 2 de Lavado: los servicios por código de §5.1, con «+»
		// instantáneo para los de una sola variante.
		String lavado = mockMvc.perform(get("/ordenes/botones").param("grupo", "lavado")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(lavado).contains("Lavado de ropa", "Lavado express", "Edredón", "+ Tenis",
				"+ Tapete pequeño", "+ Mochila");

		// Nivel 3: una variante activa por botón; la dada de baja no aparece.
		String edredon = mockMvc.perform(get("/ordenes/botones")
				.param("servicio", String.valueOf(servicio("EDREDON").id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(edredon).contains("+ Individual", "+ Matrimonial", "+ Kingsize");
		String planchado = mockMvc.perform(get("/ordenes/botones")
				.param("servicio", String.valueOf(servicio("PLANCHADO").id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(planchado).contains("+ Normal", "+ Grande")
			.doesNotContain("+ Extra-grande");

		// Panel de kilos con su mínimo; el secado usa «peso ya seco» y su
		// mínimo en dinero (spec §7.2).
		String panelLavado = mockMvc.perform(get("/ordenes/botones")
				.param("servicio", String.valueOf(servicio("LAVADO").id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(panelLavado).contains("peso-panel", "cargas-panel", "Kilos",
				"Se cobra un mínimo de 5 kg.");
		String panelSecado = mockMvc.perform(get("/ordenes/botones")
				.param("servicio", String.valueOf(servicio("SECADO").id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(panelSecado).contains("Peso ya seco (kg)", "mínimo de $75.00");

		// El domicilio no está en el menú: su botón es el de abajo (ADR-055).
		String otros = mockMvc.perform(get("/ordenes/botones").param("grupo", "otros")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(otros).contains("Tintorería").doesNotContain("Servicio a domicilio");

		// La vista previa vive en HTMX, con debounce, y sin JS inline: el
		// repinto restaura el foco de la celda desde el JS local.
		assertThat(html).contains("hx-post=\"/ordenes/vista-previa\"",
				"hx-trigger=\"change delay:350ms\"");
		String js = mockMvc.perform(get("/js/lava.js")).andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(js).contains("htmx:afterSwap", "setSelectionRange", "data-dia");
	}

	@Test
	@Order(5)
	void laVistaPreviaCalculaElTotalEnServidor() throws Exception {
		Servicio lavado = servicio("LAVADO");

		String previa = mockMvc.perform(previewDeLavado("6.2"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Lavado de ropa 6.2 kg")))
			.andExpect(content().string(containsString("$124.00")))
			.andExpect(content().string(containsString("IVA incluido 16%")))
			.andReturn().getResponse().getContentAsString();

		// La fila repintada trae los campos que «Guardar» reenviará.
		assertThat(previa).contains("name=\"lineas[0].servicioId\"");
		assertThat(previa).contains("value=\"" + lavado.id() + "\"");
		assertThat(previa).contains("value=\"6.2\"");

		// Un kilo en cero no cuenta: la fila queda vacía y el total en cero.
		mockMvc.perform(previewDeLavado("0"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$0.00")))
			.andExpect(content().string(not(containsString("Lavado de ropa 0 kg"))));

		// Texto no numérico: el error queda junto a la celda, con 200 para
		// que HTMX lo intercambie.
		mockMvc.perform(previewDeLavado("seis"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El peso debe ser un número")));

		// Un servicio inexistente también se pinta en el resumen (200), no se
		// pierde en un 404 que HTMX no intercambia.
		mockMvc.perform(post("/ordenes/vista-previa")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("lineas[0].servicioId", "999999")
				.param("lineas[0].pesoGramos", "6.2"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Servicio no encontrado")));
	}

	/** Vista previa de la fila de lavado con el peso capturado. */
	private MockHttpServletRequestBuilder previewDeLavado(String peso) {
		Servicio lavado = servicio("LAVADO");
		return post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", peso)
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "");
	}

	@Test
	@Order(6)
	void guardarLaOrdenCompletaRedirigeAlDetalleConLosTotales() throws Exception {
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");

		MvcResult guardado = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(normal.id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6.2")
				.param("lineas[0].cargas", "2")
				.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"))
			.andReturn();

		String folio = folioDe(guardado.getResponse().getRedirectedUrl());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.total().centavos()).isEqualTo(12400);
		// roundHalfUp(12400 × 16, 116) = 1710, informativo.
		assertThat(orden.iva().centavos()).isEqualTo(1710);
		assertThat(orden.estado()).isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(orden.items()).hasSize(1);
		assertThat(orden.items().get(0).subtotal().centavos()).isEqualTo(12400);
		assertThat(orden.items().get(0).pesoFacturable().gramos()).isEqualTo(6200);

		mockMvc.perform(get("/ordenes/" + folio + "?aviso=guardada").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(folio)))
			.andExpect(content().string(containsString("$124.00")))
			.andExpect(content().string(containsString("Lavado de ropa 6.2 kg")))
			.andExpect(content().string(containsString("IVA incluido 16%")))
			.andExpect(content().string(containsString("Recibida")))
			.andExpect(content().string(containsString("se guardó correctamente")));
	}

	// ------------------------------------------------- errores 422 sin crear

	@Test
	@Order(7)
	void guardarSinClienteResponde422SinCrearOrden() throws Exception {
		long ordenesAntes = contarOrdenes();

		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("lineas[0].servicioId", String.valueOf(servicio("LAVADO").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6200")
				.param("lineas[0].cargas", "2")
				.param("lineas[0].descripcion", "Lavado"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("Seleccione un cliente")));

		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	@Test
	@Order(8)
	void guardarConFilasInvalidasResponde422SinCrearOrden() throws Exception {
		long ordenesAntes = contarOrdenes();
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");
		Servicio costura = servicio("COSTURA");

		// kg con más de 3 decimales: el error queda junto a la celda, se
		// conserva lo tecleado y no se crea nada.
		MvcResult resultado = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(normal.id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "4.9995")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].montoCentavos", "0")
				.param("lineas[0].descripcion", ""))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString(
					"El peso debe ser un número positivo con hasta 3 decimales.")))
			.andReturn();
		assertThat(resultado.getResponse().getContentAsString()).contains("value=\"4.9995\"");
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);

		// Costura con monto y sin descripción.
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(costura.id()))
				.param("lineas[0].varianteId", "")
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "")
				.param("lineas[0].cargas", "")
				.param("lineas[0].montoCentavos", "150.00")
				.param("lineas[0].descripcion", ""))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("Escriba la descripción del servicio.")))
			.andExpect(content().string(containsString("value=\"150.00\"")));

		// Costura con descripción y sin monto.
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(costura.id()))
				.param("lineas[0].varianteId", "")
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "")
				.param("lineas[0].cargas", "")
				.param("lineas[0].montoCentavos", "")
				.param("lineas[0].descripcion", "Ajuste de falda"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("Escriba el monto del servicio.")))
			.andExpect(content().string(containsString("value=\"Ajuste de falda\"")));

		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	@Test
	@Order(9)
	void guardarServicioNoVendibleResponde422() throws Exception {
		long ordenesAntes = contarOrdenes();
		long borrador = catalogo.crear(
				new AltaServicio("Tintorería Web", "POR_PIEZA", "0", "0", "", "", ""),
				administrador());

		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(borrador))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].descripcion", "Traje"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("no está disponible para vender")));

		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	@Test
	@Order(10)
	void guardarClienteInactivoResponde422() throws Exception {
		long ordenesAntes = contarOrdenes();
		long bajaId = clientes.crear("Cliente Baja Web", "5559876543", "", "", false,
				operador());
		clientes.desactivar(bajaId, administrador());
		Servicio lavado = servicio("LAVADO");

		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(bajaId))
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6200")
				.param("lineas[0].cargas", "2")
				.param("lineas[0].descripcion", "Lavado"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("desactivado")));

		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	// -------------------------------------------------- acciones de estado

	@Test
	@Order(11)
	void elOperadorNoCancelaNiReprocesa() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(post("/ordenes/" + folio + "/cancelar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("motivo", "El cliente lo pidió"))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/reproceso")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isForbidden());

		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
	}

	@Test
	@Order(12)
	void elAdministradorCancelaSoloConMotivo() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(post("/ordenes/" + folio + "/cancelar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("requiere un motivo")));

		mockMvc.perform(post("/ordenes/" + folio + "/cancelar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("motivo", "El cliente no recogió"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=cancelada"));

		mockMvc.perform(get("/ordenes/" + folio).with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Cancelada")))
			.andExpect(content().string(containsString("fue cancelada")))
			.andExpect(content().string(not(containsString("Cambiar a En proceso"))));
		assertThat(ordenes.porFolio(folio, administrador()).estado())
			.isEqualTo(EstadoOrden.CANCELADA);
	}

	@Test
	@Order(13)
	void lasTransicionesDesdeElDetalleSePersistenYSeAuditan() throws Exception {
		String folio = crearOrdenBasica();
		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null);

		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=procesada"));
		mockMvc.perform(get("/ordenes/" + folio + "?aviso=procesada").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString("En proceso")))
			.andExpect(content().string(containsString("La orden pasó a En proceso")));

		mockMvc.perform(post("/ordenes/" + folio + "/lista")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=lista"));
		mockMvc.perform(get("/ordenes/" + folio + "?aviso=lista").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString("La orden cambió a Lista")));

		assertThat(ordenes.porFolio(folio, operador()).estado()).isEqualTo(EstadoOrden.LISTA);
		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null))
			.isEqualTo(eventosAntes + 2);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(14)
	void elDetalleMuestraLasAccionesSegunRolYEstado() throws Exception {
		String folio = crearOrdenBasica();

		// El operador ve la acción de avanzar y el aviso, sin botón de cancelar.
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Cambiar a En proceso")))
			.andExpect(content().string(containsString("Solo el administrador puede cancelar")))
			.andExpect(content().string(not(containsString("Cancelar orden"))));

		// El administrador sí tiene el bloque de cancelación con confirmación.
		mockMvc.perform(get("/ordenes/" + folio).with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Cancelar orden")))
			.andExpect(content().string(containsString(
					"¿Está seguro de que desea cancelar esta orden?")));
	}

	@Test
	@Order(15)
	void elDetalleAvisaLaCosturaPendienteYOcultaElAvance() throws Exception {
		String folio = crearOrdenConCostura();

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(
					"costura pendiente de autorización")))
			.andExpect(content().string(not(containsString("Cambiar a En proceso"))));

		// En la lista también sale el aviso (UX §11).
		mockMvc.perform(get("/ordenes").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(
					"Costura pendiente de autorización del administrador")));
	}

	@Test
	@Order(16)
	void elDetalleDeUnFolioInexistenteResponde404() throws Exception {
		mockMvc.perform(get("/ordenes/LAV-2026-999999")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isNotFound());
	}

	// --------------------------------------------------------------- lista

	@Test
	@Order(17)
	void laListaFiltraPorFolioClienteEstadoYFecha() throws Exception {
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");
		String folioA = crearOrdenBasica();

		long otroId = clientes.crear("Otro Cliente", "5559876543", "", "", false, operador());
		String folioB = ordenes.crear(otroId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1,
						5000, 1, "Lavado mínimo")),
				null, null, operador());
		ordenes.cambiarEstado(folioB, EstadoOrden.EN_PROCESO, null, operador());

		// Folio exacto.
		mockMvc.perform(get("/ordenes").param("folio", folioA)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(folioA)))
			.andExpect(content().string(not(containsString(folioB))));
		mockMvc.perform(get("/ordenes").param("folio", "LAV-2026-999999")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString("No se encontraron órdenes")));

		// Texto de cliente, sin acentos ni mayúsculas.
		mockMvc.perform(get("/ordenes").param("q", "OTRO")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString(folioB)))
			.andExpect(content().string(not(containsString(folioA))));

		// Estado.
		mockMvc.perform(get("/ordenes").param("estado", "EN_PROCESO")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString(folioB)))
			.andExpect(content().string(not(containsString(folioA))));

		// Fecha de negocio (reloj congelado en 2026-06-15).
		mockMvc.perform(get("/ordenes").param("fecha", "2026-06-15")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString(folioA)))
			.andExpect(content().string(containsString(folioB)));
		mockMvc.perform(get("/ordenes").param("fecha", "2026-06-14")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString("No se encontraron órdenes")));
		mockMvc.perform(get("/ordenes").param("fecha", "no-es-fecha")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("no es válida")));

		// Estado desconocido: rechazo de regla (422), no una lista vacía.
		mockMvc.perform(get("/ordenes").param("estado", "CUALQUIERA")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isUnprocessableEntity());

		// El texto de cliente es literal: %, _ y \ no actúan como comodines
		// (ADR-048) y ninguna búsqueda por esos caracteres encuentra órdenes.
		for (String comodin : new String[] { "%", "_", "\\" }) {
			mockMvc.perform(get("/ordenes").param("q", comodin)
					.with(user("operadora.uno").roles("OPERADOR")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("No se encontraron órdenes")));
		}
	}

	// ------------------------------------------- pantallas y round-trip

	@Test
	@Order(18)
	void elDetalleMuestraAnticipoYSaldoSinBotonEntregada() throws Exception {
		String folio = crearOrdenBasica();

		// Fase 2 (ADR-060): el detalle sí muestra anticipo/saldo y pagos.
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Anticipo")))
			.andExpect(content().string(containsString("Saldo")))
			.andExpect(content().string(not(containsString("Promoción"))))
			.andExpect(content().string(not(containsString("promoción"))))
			.andExpect(content().string(not(containsString("Domicilio"))))
			.andExpect(content().string(not(containsString("Entregada"))))
			.andExpect(content().string(not(containsString("/entregar"))));
	}

	@Test
	@Order(19)
	void elAltaRapidaDesdeLaCapturaComponeElClienteIdUsable() throws Exception {
		// El formulario vacío que abre el botón «Crear cliente nuevo».
		mockMvc.perform(get("/clientes/rapido").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("rapido-nombre")))
			.andExpect(content().string(containsString("Guardar cliente")));

		// El alta devuelve el bloque seleccionado con el oculto clienteId.
		String bloque = mockMvc.perform(post("/clientes/rapido")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("nombre", "Cliente Rápido")
				.param("telefono", "5551112222"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(bloque).contains("name=\"clienteId\"");
		String clienteRapido = parametro(bloque, "clienteId");

		// Ese oculto sirve para guardar la nota completa.
		Servicio lavado = servicio("LAVADO");
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", clienteRapido)
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6200")
				.param("lineas[0].cargas", "2")
				.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"));
	}

	@Test
	@Order(20)
	void laDescripcionConHtmlSeEscapaEnElDetalle() throws Exception {
		// La costura es el único texto libre de la nota: ahí se comprueba el
		// escape (las demás descripciones las compone el servidor).
		Servicio costura = servicio("COSTURA");
		MvcResult guardado = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(costura.id()))
				.param("lineas[0].varianteId", "")
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "")
				.param("lineas[0].cargas", "")
				.param("lineas[0].montoCentavos", "150.00")
				.param("lineas[0].descripcion", "<script>alert(\"x\")</script>"))
			.andExpect(status().is3xxRedirection())
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("&lt;script&gt;")))
			.andExpect(content().string(not(containsString("<script>alert"))));
	}

	@Test
	@Order(21)
	void laNotaGuardaExactamenteLoQueMuestraElRoundTrip() throws Exception {
		Servicio lavado = servicio("LAVADO");
		Servicio planchado = servicio("PLANCHADO");
		VarianteServicio normal = variante(lavado, "Normal");

		// 1) La nota nace vacía y se llena con los botones del catálogo
		//    (ADR-055): kilos para lavado, +1 por variante de planchado.
		String notaVacia = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(contar(notaVacia, "lineas[")).isZero();

		String vista = agregarFila(notaVacia, String.valueOf(lavado.id()),
				String.valueOf(normal.id()), "6.2", "2");
		vista = agregarFila(vista, String.valueOf(planchado.id()),
				String.valueOf(variante(planchado, "Normal").id()), null, null);
		vista = agregarFila(vista, String.valueOf(planchado.id()),
				String.valueOf(variante(planchado, "Grande").id()), null, null);

		// Lavado: 6.2 kg × $20.00 = $124.00. Planchado: 1 + 2 unidades →
		// tramo de 3 ($45.00) prorrateado en $15.00 y $30.00 (spec §7.1).
		assertThat(vista).contains("$124.00", "$15.00", "$30.00");
		assertThat(vista).contains("Llevas 3 unidades = $45.00");
		String totalPrevio = totalEn(vista);
		assertThat(totalPrevio).isEqualTo("$169.00");

		// 2) Guardar reenviando TODO lo que el servidor renderizó.
		Map<String, String> guardables = camposDe(vista);
		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(clienteId));
		guardables.forEach((nombre, valor) -> guardar.param(nombre, valor));
		MvcResult guardado = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"))
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		// Paridad: las líneas y el total guardados son exactamente los mostrados.
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.items()).hasSize(3);
		assertThat(orden.items().get(0).descripcion()).isEqualTo("Lavado de ropa 6.2 kg");
		assertThat(orden.items().get(1).subtotal().centavos()).isEqualTo(1500);
		assertThat(orden.items().get(2).subtotal().centavos()).isEqualTo(3000);
		assertThat(orden.total().centavos()).isEqualTo(16900);

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(totalEn(detalle)).isEqualTo(totalPrevio);
	}

	@Test
	@Order(22)
	void previsualizarYCrearDanLosMismosTotales() {
		Servicio lavado = servicio("LAVADO");
		Servicio tenis = servicio("TENIS");
		List<LineaSolicitada> lineas = List.of(
				new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200, 2,
						"Lavado de ropa 6.2 kg"),
				new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 2, 0, 1,
						"Tenis Único x 2"));

		OrdenCalculada previa = ordenes.previsualizar(lineas);
		String folio = ordenes.crear(clienteId, lineas, null, null, operador());
		Orden creada = ordenes.porFolio(folio, operador());

		assertThat(creada.subtotal()).isEqualTo(previa.subtotal());
		assertThat(creada.total()).isEqualTo(previa.total());
		assertThat(creada.iva()).isEqualTo(previa.iva());
		assertThat(creada.items()).hasSize(2);
		for (int i = 0; i < previa.lineas().size(); i++) {
			assertThat(creada.items().get(i).subtotal())
				.isEqualTo(previa.lineas().get(i).subtotal());
			assertThat(creada.items().get(i).iva()).isEqualTo(previa.lineas().get(i).iva());
		}
	}

	@Test
	@Order(23)
	void elMontoDeCosturaSeCapturaEnPunitConElMismoFormatoQueElCatalogo() throws Exception {
		Servicio costura = servicio("COSTURA");

		// Misma gramática que en el catálogo (L3): $ opcional y comas de miles.
		String previa = mockMvc.perform(previewDeCostura("$1,050.50", "Ajuste de falda"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$1,050.50")))
			.andReturn().getResponse().getContentAsString();
		assertThat(previa).contains("value=\"Ajuste de falda\"");
		// En la costura, el monto se teclea en la columna «P. Unit».
		assertThat(previa).contains("placeholder=\"A convenir\"");

		// Los textos de error siguen siendo los de esta pantalla (L3).
		mockMvc.perform(previewDeCostura("-5", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El monto no puede ser negativo.")));
		mockMvc.perform(previewDeCostura("abc", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El monto debe ser un número.")));
		mockMvc.perform(previewDeCostura("20.005", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(
					containsString("El monto admite como máximo 2 decimales.")));
	}

	/** Vista previa de una fila de costura con el monto capturado. */
	private MockHttpServletRequestBuilder previewDeCostura(String monto, String descripcion) {
		Servicio costura = servicio("COSTURA");
		return post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("lineas[0].servicioId", String.valueOf(costura.id()))
			.param("lineas[0].varianteId", "")
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "")
			.param("lineas[0].cargas", "")
			.param("lineas[0].montoCentavos", monto)
			.param("lineas[0].descripcion", descripcion);
	}

	@Test
	@Order(24)
	void laCosturaAgregaUnaFilaQuedaPendienteYBloqueaElAvance() throws Exception {
		Servicio costura = servicio("COSTURA");
		String notaVacia = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Sin filas precargadas (ADR-055): la costura entra con su panel de
		// concepto y costo, y cada Agregar es un renglón aparte.
		assertThat(contar(notaVacia, "placeholder=\"A convenir\"")).isZero();
		String conAgregada = agregarFilaVariable(notaVacia, String.valueOf(costura.id()),
				"Ajuste de falda", "150.00");
		assertThat(contar(conAgregada, "placeholder=\"A convenir\"")).isEqualTo(1);
		assertThat(conAgregada).contains("value=\"Ajuste de falda\"");

		// Dos costuras en la misma orden.
		MvcResult guardado = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(costura.id()))
				.param("lineas[0].varianteId", "")
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "")
				.param("lineas[0].cargas", "")
				.param("lineas[0].montoCentavos", "150.00")
				.param("lineas[0].descripcion", "Ajuste de falda")
				.param("lineas[1].servicioId", String.valueOf(costura.id()))
				.param("lineas[1].varianteId", "")
				.param("lineas[1].cantidad", "1")
				.param("lineas[1].pesoGramos", "")
				.param("lineas[1].cargas", "")
				.param("lineas[1].montoCentavos", "100.00")
				.param("lineas[1].descripcion", "Cierre de blusa"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"))
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.items()).hasSize(2);
		assertThat(orden.total().centavos()).isEqualTo(25000);

		// La costura queda pendiente de autorización y bloquea el avance.
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("costura pendiente de autorización")))
			.andExpect(content().string(not(containsString("Cambiar a En proceso"))));
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
	}

	@Test
	@Order(25)
	void laFechaDeEntregaTieneLasCasillasDelDiaYElTextoLegal() throws Exception {
		// La nota física: casillas L M M J V S y el texto de los 15 días.
		String captura = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		for (int dia = 1; dia <= 6; dia++) {
			assertThat(captura).contains("data-dia=\"" + dia + "\"");
		}
		assertThat(captura).contains(">L</button>", ">M</button>", ">J</button>", ">V</button>",
				">S</button>");
		assertThat(captura).contains(
				"15 días después de la fecha de entrega no nos hacemos responsables");

		// ADR-057: la fecha base de las casillas la renderiza el servidor, en
		// la zona del negocio (mismo reloj que valida), junto al id del
		// lavado express que permite la entrega hoy; la lógica de +7 vive en
		// lava.js.
		assertThat(captura).contains("data-hoy=\"2026-06-15\"");
		assertThat(captura).contains("data-express=\"" + servicio("EXPRESS").id() + "\"");
		String js = mockMvc.perform(get("/js/lava.js")).andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(js).contains("data-hoy", "data-express", "incluyeExpress", "delta = 7");

		// Con la fecha precargada, la casilla que toca aparece marcada.
		LocalDate entrega = LocalDate.of(2026, 6, 19);
		int dia = entrega.getDayOfWeek().getValue();
		String repintada = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("fechaEntrega", entrega.toString())
				.param("lineas[0].servicioId", String.valueOf(servicio("LAVADO").id()))
				.param("lineas[0].varianteId",
						String.valueOf(variante(servicio("LAVADO"), "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "abc")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].montoCentavos", "0")
				.param("lineas[0].descripcion", ""))
			.andExpect(status().isUnprocessableEntity())
			.andReturn().getResponse().getContentAsString();

		assertThat(repintada).contains("value=\"" + entrega + "\"");
		Matcher casilla = Pattern
			.compile("<button[^>]*data-dia=\"" + dia + "\"[^>]*>")
			.matcher(repintada);
		assertThat(casilla.find())
			.as("la casilla del día %s está en la nota", dia)
			.isTrue();
		assertThat(casilla.group()).contains("activa");
	}

	@Test
	@Order(26)
	void elClienteElegidoSePintaConNombreDomicilioYTelefono() throws Exception {
		// Un cliente con domicilio, para ver los tres renglones de la nota.
		long conDomicilio = clientes.crear("Cliente con Domicilio", "5554443333",
				"Calle Sintética #10", "", false, operador());

		String repintada = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(conDomicilio))
				.param("fechaEntrega", "")
				.param("lineas[0].servicioId", String.valueOf(servicio("LAVADO").id()))
				.param("lineas[0].varianteId",
						String.valueOf(variante(servicio("LAVADO"), "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "abc")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].montoCentavos", "0")
				.param("lineas[0].descripcion", ""))
			.andExpect(status().isUnprocessableEntity())
			.andReturn().getResponse().getContentAsString();

		// Orden de la nota física: Nombre → Domicilio → Teléfono.
		int bloque = repintada.indexOf("id=\"cliente-seleccionado\"");
		assertThat(bloque).isNotNegative();
		String tarjeta = repintada.substring(bloque,
				repintada.indexOf("</div>", bloque));
		int nombre = tarjeta.indexOf("Nombre:");
		int domicilio = tarjeta.indexOf("Domicilio:");
		int telefono = tarjeta.indexOf("Teléfono:");
		assertThat(nombre).isNotNegative();
		assertThat(domicilio).isNotNegative();
		assertThat(telefono).isNotNegative();
		assertThat(nombre).isLessThan(domicilio);
		assertThat(domicilio).isLessThan(telefono);
		assertThat(tarjeta).contains("Cliente con Domicilio", "Calle Sintética #10",
				"5554443333");
	}

	@Test
	@Order(27)
	void guardarSinFilasNoConsumeElFolio() throws Exception {
		long ordenesAntes = contarOrdenes();
		String primerFolio = crearOrdenBasica();
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes + 1);

		// Ninguna fila con importe: 422 y el guardado no llega a tocar la
		// secuencia de folios (spec §8: el folio se asigna dentro de la
		// transacción, que aquí ni se abre).
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId)))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString(
					"Agregue al menos un servicio con los botones de arriba.")));
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes + 1);

		// La siguiente orden sigue la secuencia sin saltos.
		String segundoFolio = crearOrdenBasica();
		assertThat(numeroDeFolio(segundoFolio)).isEqualTo(numeroDeFolio(primerFolio) + 1);
	}

	@Test
	@Order(28)
	void elMenuDeBotonesSeAdaptaAlCatalogoSinRecompilar() throws Exception {
		// Un servicio nuevo cae en «Otros servicios» sin tocar el código
		// (ADR-055): es la prueba de que los botones se derivan.
		long gorra = catalogo.crear(new AltaServicio("Gorra", "POR_PIEZA", "0", "0",
				"Único", "5000", ""), administrador());
		assertThat(menu("grupo", "otros")).contains("Gorra");

		// Un borrador (sin precio) no aparece en ningún grupo.
		catalogo.crear(new AltaServicio("Bufanda", "POR_PIEZA", "0", "0", "", "", ""),
				administrador());
		assertThat(menu("grupo", "otros")).doesNotContain("Bufanda");

		// Una cuarta variante de Edredón aparece en el nivel 3.
		catalogo.agregarVariante(servicio("EDREDON").id(), "Queen", "13000", "",
				administrador());
		assertThat(menu("servicio", String.valueOf(servicio("EDREDON").id())))
			.contains("+ Queen");

		// Un grupo sin vendibles no se renderiza: desactivar Secado lo quita.
		catalogo.desactivar(servicio("SECADO").id(), administrador());
		String captura = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(captura).doesNotContain(">Secado</button>")
			.contains(">Lavado</button>", ">Otros servicios</button>");

		// Limpieza para las pruebas siguientes.
		catalogo.activar(servicio("SECADO").id(), administrador());
	}

	/** La respuesta del nivel de botones con los parámetros dados. */
	private String menu(String... params) throws Exception {
		var peticion = get("/ordenes/botones").with(user("operadora.uno").roles("OPERADOR"));
		for (int i = 0; i < params.length; i += 2) {
			peticion.param(params[i], params[i + 1]);
		}
		return mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	@Test
	@Order(29)
	void elPanelDeDomicilioAgregaActualizaYQuitaUnaVez() throws Exception {
		// El domicilio exige un cliente con dirección y teléfono de 10
		// dígitos (ADR-058); con sus datos el flujo es el de siempre.
		long conDatos = clientes.crear("Cliente con Datos", "5551110000",
				"Calle Datos #1", "", false, operador());

		// El botón inferior existe porque DOMICILIO está vendible (V9, ADR-055).
		String captura = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(captura).contains(">+ Servicio a Domicilio</button>");

		// El panel carga con HTMX y su preview calcula solo el costo final:
		// sin desglose (ADR-055).
		String panel = mockMvc.perform(get("/ordenes/domicilio/panel")
				.param("clienteId", String.valueOf(conDatos))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(panel).contains("Kilómetros de ida", "Costo a cobrar: —");
		String cliente = String.valueOf(conDatos);
		assertThat(previewDomicilio(cliente, "5", null)).contains("Costo a cobrar: $81.00");
		assertThat(previewDomicilio(cliente, "1", null))
			.contains("Costo a cobrar: $30.00 (mínimo)");
		assertThat(previewDomicilio(cliente, "seis", null))
			.contains("Los kilómetros deben ser un número positivo");

		Servicio lavado = servicio("LAVADO");
		Map<String, String> fila = new LinkedHashMap<>();
		fila.put("lineas[0].servicioId", String.valueOf(lavado.id()));
		fila.put("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()));
		fila.put("lineas[0].cantidad", "1");
		fila.put("lineas[0].pesoGramos", "6.2");
		fila.put("lineas[0].cargas", "2");
		fila.put("lineas[0].montoCentavos", "0");
		fila.put("lineas[0].descripcion", "Lavado de ropa 6.2 kg");

		// Agregar: la nota sale con el renglón de domicilio y el total con
		// el cargo una sola vez (12400 + 8100).
		String conDomicilio = ejecutarVistaPrevia(fila, "clienteId", cliente, "domicilio",
				"agregar", "km", "5");
		assertThat(conDomicilio).contains("<td>Servicio a domicilio</td>");
		assertThat(totalEn(conDomicilio)).isEqualTo("$205.00");

		// Actualizar con otros km reemplaza el cargo (sigue siendo uno).
		String actualizado = ejecutarVistaPrevia(fila, "clienteId", cliente, "domicilio",
				"actualizar", "km", "1");
		assertThat(actualizado).contains("$30.00 (mínimo)");
		assertThat(totalEn(actualizado)).isEqualTo("$154.00");

		// Quitar: desaparece el renglón y el total vuelve a ser solo el de
		// las líneas.
		String sinDomicilio = ejecutarVistaPrevia(fila, "clienteId", cliente, "domicilio",
				"quitar");
		assertThat(sinDomicilio).doesNotContain("<td>Servicio a domicilio</td>");
		assertThat(totalEn(sinDomicilio)).isEqualTo("$124.00");

		// Km inválido al agregar: error claro y sin cargo.
		String error = ejecutarVistaPrevia(fila, "domicilio", "agregar", "km", "abc");
		assertThat(error).contains("Los kilómetros deben ser un número positivo");
		assertThat(error).doesNotContain("<td>Servicio a domicilio</td>");
		assertThat(totalEn(error)).isEqualTo("$124.00");
	}

	@Test
	@Order(30)
	void cadaAgregarDeKiloCreaUnaCargaConSuPropioMinimo() throws Exception {
		Servicio lavado = servicio("LAVADO");
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Dos Agregares = dos líneas, cada una con su mínimo (ADR-055).
		String conUna = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "6.2", "2");
		String conDos = agregarFila(conUna, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "3", "1");

		assertThat(conDos).contains("Carga 1", "Carga 2");
		// 6.2 kg → $124.00; 3 kg → mínimo de5 kg → $100.00 (spec §7.2).
		assertThat(conDos).contains("$124.00", "$100.00");
		assertThat(totalEn(conDos)).isEqualTo("$224.00");
		// El aviso de mínimo queda junto a la fila que lo provoca.
		assertThat(conDos).contains("Se cobra el mínimo de 5 kg");
	}

	@Test
	@Order(31)
	void lasPiezasRepetidasSumanEnLaMismaFila() throws Exception {
		Servicio tenis = servicio("TENIS");
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		String uno = agregarFila(nota, String.valueOf(tenis.id()),
				String.valueOf(variante(tenis, "Único").id()), null, null);
		String dos = agregarFila(uno, String.valueOf(tenis.id()),
				String.valueOf(variante(tenis, "Único").id()), null, null);

		// La segunda vez suma en la MISMA fila: una sola línea con cantidad2.
		assertThat(valorDe(etiquetaDe(dos, "lineas[0].cantidad"))).isEqualTo("2");
		assertThat(etiquetaDe(dos, "lineas[1].servicioId")).isNull();
		//2 tenis × $100.00 (spec §7.2).
		assertThat(totalEn(dos)).isEqualTo("$200.00");
	}

	@Test
	@Order(32)
	void elPlanchadoMuestraElBannerDeTramoYPorTramo() throws Exception {
		Servicio planchado = servicio("PLANCHADO");
		Servicio especial = servicio("PLANCHADO_ESPECIAL");
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Cinco normales = cinco unidades: banner y tramo en el servidor.
		String cinco = nota;
		for (int i = 0; i < 5; i++) {
			cinco = agregarFila(cinco, String.valueOf(planchado.id()),
					String.valueOf(variante(planchado, "Normal").id()), null, null);
		}
		assertThat(cinco).contains("Llevas 5 unidades = $75.00");
		// El P. Unit de las filas con tramo dice «Por tramo» (ADR-055).
		assertThat(cinco).contains("Por tramo");
		assertThat(totalEn(cinco)).isEqualTo("$75.00");

		// El especial va aparte: no suma unidades al tramo (spec §7.2:
		//5 normales +1 especial = 7500 + 6000 = $135.00).
		String conEspecial = agregarFila(cinco, String.valueOf(especial.id()),
				String.valueOf(variante(especial, "Único").id()), null, null);
		assertThat(conEspecial).contains("Llevas 5 unidades = $75.00");
		assertThat(totalEn(conEspecial)).isEqualTo("$135.00");
	}

	@Test
	@Order(33)
	void laTintoreriaNoApareceComoCosturaPendienteNiRetieneTickets() throws Exception {
		Servicio tintoreria = servicio("TINTORERIA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1, "Traje de lana",
						null, 15000)),
				null, null, operador());

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Sin bloqueo de autorización ni de tickets (ADR-055): ni el aviso
		// de costura pendiente, ni el avance trabado, y las tres copias en
		// su sección.
		assertThat(detalle).doesNotContain("costura pendiente de autorización");
		assertThat(detalle).contains("Cambiar a En proceso");
		assertThat(detalle).contains("<h2>Tickets</h2>", "Impreso");
	}

	// ------------------------------------- secado pendiente y modos (ADR-056)

	@Test
	@Order(34)
	void elPanelDeSecadoAgregaLaLineaPorPesarYElDetalleLaPinta() throws Exception {
		Servicio secado = servicio("SECADO");

		// El panel de Secado trae la casilla «Aún no lo peso» (ADR-056).
		String panel = mockMvc.perform(get("/ordenes/botones")
				.param("servicio", String.valueOf(secado.id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(panel).contains("Aún no lo peso");

		// Sin la casilla, un secado vacío no produce línea (spec §7).
		String captura = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		String sinMarca = agregarFila(captura, String.valueOf(secado.id()),
				String.valueOf(variante(secado, "Normal").id()), null, null);
		assertThat(totalEn(sinMarca)).isEqualTo("$0.00");
		assertThat(sinMarca).doesNotContain("Por pesar");

		// Con la casilla la línea entra marcada: «Por pesar» en Cant. e
		// Importe, la descripción con su marca y sin importe en el total.
		var pendiente = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("agregar", String.valueOf(secado.id()))
			.param("variante", String.valueOf(variante(secado, "Normal").id()))
			.param("pendiente", "true");
		String marcada = mockMvc.perform(pendiente)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(marcada).contains("Por pesar", "Secado (por pesar en seco)");
		assertThat(parametro(marcada, "lineas[0].pendiente")).isEqualTo("true");
		assertThat(totalEn(marcada)).isEqualTo("$0.00");
		// Sin kilos no hay mínimo que avisar todavía.
		assertThat(marcada).doesNotContain("Se cobra el mínimo");

		// Guardar con round-trip: la marca viaja en el oculto de la fila.
		Map<String, String> guardables = camposDe(marcada);
		guardables.put("lineas[0].pendiente", "true");
		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(clienteId));
		guardables.forEach((nombre, valor) -> guardar.param(nombre, valor));
		MvcResult guardado = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"))
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.items()).hasSize(1);
		assertThat(orden.total().centavos()).isZero();
		assertThat(orden.items().get(0).descripcion()).isEqualTo("Secado (por pesar en seco)");
		assertThat(orden.items().get(0).peso().gramos()).isZero();
		assertThat(orden.items().get(0).subtotal().centavos()).isZero();

		// El detalle pinta «Por pesar» en peso y subtotal, no un $0.00.
		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(contar(detalle, "<td>Por pesar</td>")).isEqualTo(2);
		assertThat(detalle).contains("Secado (por pesar en seco)", "Modificar orden");

		// En proceso el secado no bloquea, pero LISTA espera los kilos.
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		String enProceso = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(enProceso).contains("Modificar orden");
		mockMvc.perform(post("/ordenes/" + folio + "/lista")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"Hay un secado por pesar en seco")));
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);

		// Capturar los kilos en la nota: la línea pasa a cálculo normal con
		// su mínimo y su aviso (ADR-056).
		Map<String, String> conKilos = new LinkedHashMap<>(camposDe(marcada));
		conKilos.put("lineas[0].pesoGramos", "4");
		conKilos.put("lineas[0].pendiente", "false");
		var capturando = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("folio", folio);
		conKilos.forEach((nombre, valor) -> capturando.param(nombre, valor));
		String pesada = mockMvc.perform(capturando)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(pesada).contains("Se cobra el mínimo de $75.00");
		assertThat(totalEn(pesada)).isEqualTo("$75.00");
	}

	@Test
	@Order(35)
	void laMarcaDePendienteEnOtroServicioSeRechazaEnLaNota() throws Exception {
		Servicio lavado = servicio("LAVADO");
		long ordenesAntes = contarOrdenes();

		// La nota repinta el motivo del dominio junto al resumen…
		var previa = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("agregar", String.valueOf(lavado.id()))
			.param("variante", String.valueOf(variante(lavado, "Normal").id()))
			.param("pendiente", "true");
		String nota = mockMvc.perform(previa)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(nota).contains(
				"La marca de secado pendiente solo aplica al servicio Secado.");

		// …y el guardado lo bloquea con422, sin consumir folio.
		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId",
					String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "")
			.param("lineas[0].cargas", "1")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].pendiente", "true");
		mockMvc.perform(guardar)
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"La marca de secado pendiente solo aplica al servicio Secado.")));
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	@Test
	@Order(36)
	void elDomicilioSeCalculaSegunElModoElegidoEnElPanel() throws Exception {
		// El panel solo calcula con un cliente completo (ADR-058).
		long conEnvio = clientes.crear("Cliente con Envío", "5559998887",
				"Calle Siete #7", "", false, operador());
		String cliente = String.valueOf(conEnvio);

		// El panel trae los dos modos de entrega (ADR-056).
		String panel = mockMvc.perform(get("/ordenes/domicilio/panel")
				.param("clienteId", cliente)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(panel).contains("¿Qué se hará?", "Recoger y entregar", "Solo entrega");

		// El costo cambia con el modo:5 km completos $81.00,5 km solo
		// entrega $41.00 y1 km solo entrega el mínimo de $30.00.
		assertThat(previewDomicilio(cliente, "5", "COMPLETO"))
			.contains("Costo a cobrar: $81.00");
		assertThat(previewDomicilio(cliente, "5", "SOLO_ENTREGA"))
			.contains("Costo a cobrar: $41.00");
		assertThat(previewDomicilio(cliente, "1", "SOLO_ENTREGA"))
			.contains("Costo a cobrar: $30.00 (mínimo)");
		// Sin modo explícito sigue siendo recoger y entregar.
		assertThat(previewDomicilio(cliente, "5", null)).contains("Costo a cobrar: $81.00");

		// Guardar con solo entrega: el total lleva $41.00 de domicilio.
		Servicio lavado = servicio("LAVADO");
		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(conEnvio))
			.param("domicilioKm", "5")
			.param("domicilioModo", "SOLO_ENTREGA")
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg");
		MvcResult guardado = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.domicilio().centavos()).isEqualTo(4100);
		assertThat(orden.total().centavos()).isEqualTo(12400 + 4100);
		// El snapshot guarda modo y factor junto a los parámetros (ADR-056).
		assertThat(orden.domicilioDetalle()).contains("\"modo\":\"SOLO_ENTREGA\"")
			.contains("\"factor_viaje\":2")
			.contains("\"viaje_metros\":10000");

		// La nota de edición sigue mostrando solo «Servicio a domicilio» +
		// costo, y el detalle no expone el desglose del snapshot.
		String nota = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(nota).contains("<td>Servicio a domicilio</td>", "$41.00");
		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(totalEn(detalle)).isEqualTo("$165.00");
		assertThat(detalle).doesNotContain("factor_viaje");
	}

	// ------------------------------------- entrega hoy solo con express (ADR-057)

	@Test
	@Order(38)
	void laEntregaHoySoloSePermiteConLavadoExpress() throws Exception {
		Servicio lavado = servicio("LAVADO");
		Servicio express = servicio("EXPRESS");
		// Hoy en la zona de negocio con el reloj congelado de esta clase.
		String hoy = "2026-06-15";
		long ordenesAntes = contarOrdenes();
		int foliosAntes = ultimoNumeroDeFolio();
		long conEnvio = clientes.crear("Cliente Entrega Hoy", "5556543210",
				"Calle Ocho #8", "", false, operador());

		// Sin express:422 con el motivo junto al campo de fecha, la fecha
		// tecleada conservada, la casilla del lunes marcada y nada persistido.
		// Elegir hoy con la casilla del mismo día (p. ej. martes→martes)
		// produce exactamente esta fecha: la regla del servidor la cubre.
		var sinExpress = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(conEnvio))
			.param("fechaEntrega", hoy)
			.param("domicilioKm", "5")
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg");
		String rechazada = mockMvc.perform(sinExpress)
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"La entrega hoy solo aplica si la orden incluye lavado express.")))
			.andReturn().getResponse().getContentAsString();

		// La nota repintada conserva cliente, línea, domicilio y la fecha.
		assertThat(parametro(rechazada, "clienteId")).isEqualTo(String.valueOf(conEnvio));
		assertThat(rechazada).contains("name=\"lineas[0].servicioId\"");
		assertThat(parametro(rechazada, "domicilioKm")).isEqualTo("5");
		assertThat(rechazada).contains("<td>Servicio a domicilio</td>", "$81.00");
		assertThat(parametro(rechazada, "fechaEntrega")).isEqualTo(hoy);
		assertThat(rechazada).contains("id=\"fecha-entrega-error\"");
		Matcher casilla = Pattern.compile("<button[^>]*data-dia=\"1\"[^>]*>")
			.matcher(rechazada);
		assertThat(casilla.find()).as("la casilla del lunes está en la nota").isTrue();
		assertThat(casilla.group()).contains("activa");
		// Ni orden ni folio consumido.
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
		assertThat(ultimoNumeroDeFolio()).isEqualTo(foliosAntes);

		// Con express (kilos > 0): la entrega hoy se guarda.
		var conExpress = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("fechaEntrega", hoy)
			.param("lineas[0].servicioId", String.valueOf(express.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(express, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "1")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado express 6.2 kg");
		MvcResult guardado = mockMvc.perform(conExpress)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"))
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.fechaEntregaEstimada()).isEqualTo(LocalDate.parse(hoy));
		assertThat(orden.items()).hasSize(1);
		assertThat(orden.items().get(0).servicioId()).isEqualTo(express.id());
		assertThat(orden.items().get(0).peso().gramos()).isEqualTo(6200);
	}

	// --------------------- domicilio: datos del cliente en el panel (ADR-058)

	@Test
	@Order(42)
	void elTelefonoDuplicadoEnElPanelPideConfirmacionYNoPierdeKmNiModo() throws Exception {
		// MEDIUM-1: un teléfono ya registrado en el panel no se guarda en
		// silencio ni se pierde lo tecleado; se muestran las coincidencias y
		// se pide confirmación explícita.
		long duplicado = clientes.crear("Cliente Panel Duplicado", "", "", "", false,
				operador());
		String cliente = String.valueOf(duplicado);
		long editadosAntes = auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null,
				null);

		String aviso = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", cliente)
				.param("domicilioKm", "")
				.param("km", "5")
				.param("domicilioModo", "SOLO_ENTREGA")
				.param("direccion", "Calle Duplicada #4")
				.param("telefono", "5551234567"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(aviso).contains("Ese teléfono ya está registrado.",
				"Guardar de todos modos", "Cliente de Prueba", "5551234567");
		assertThat(aviso).contains("/ordenes/domicilio/cliente?confirmar=true");
		// No se guardó ni se auditó nada, y la tarjeta no se repinta.
		Cliente intacto = clientes.porId(duplicado);
		assertThat(intacto.direccion()).isEmpty();
		assertThat(intacto.telefono()).isEmpty();
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null))
			.isEqualTo(editadosAntes);
		assertThat(aviso).doesNotContain("hx-swap-oob");
		// Lo tecleado sigue en el formulario: km, modo y datos.
		assertThat(parametro(aviso, "km")).isEqualTo("5");
		Matcher modo = Pattern
			.compile("name=\"domicilioModo\" value=\"SOLO_ENTREGA\"[^>]*checked",
					Pattern.DOTALL)
			.matcher(aviso);
		assertThat(modo.find()).as("el modo elegido sigue marcado").isTrue();
		assertThat(aviso).contains("Calle Duplicada #4", "5551234567");

		// El reenvío con confirmar=true guarda los datos, quita el aviso y
		// calcula el costo con los km y el modo conservados.
		String guardado = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", cliente)
				.param("domicilioKm", "")
				.param("km", "5")
				.param("domicilioModo", "SOLO_ENTREGA")
				.param("confirmar", "true")
				.param("direccion", "Calle Duplicada #4")
				.param("telefono", "5551234567"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		Cliente actualizado = clientes.porId(duplicado);
		assertThat(actualizado.direccion()).isEqualTo("Calle Duplicada #4");
		assertThat(actualizado.telefono()).isEqualTo("5551234567");
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null))
			.isEqualTo(editadosAntes + 1);
		assertThat(guardado).contains("Costo a cobrar: $41.00");
		// El bloque de datos queda siempre visible para corregir (Tanda B, defecto 1).
		assertThat(guardado).contains("Guardar datos del cliente");
		assertThat(guardado).doesNotContain("Guardar de todos modos",
				"Ese teléfono ya está registrado");
		assertThat(guardado).contains("hx-swap-oob", "Calle Duplicada #4",
				"5551234567");
	}


	@Test
	@Order(39)
	void elPanelDeDomicilioPideLosDatosDelClienteAntesDeCalcular() throws Exception {
		// Cliente sin dirección ni teléfono: el domicilio no puede calcularse.
		long sinDatos = clientes.crear("Cliente Sin Datos", "", "", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		Map<String, String> fila = new LinkedHashMap<>();
		fila.put("lineas[0].servicioId", String.valueOf(lavado.id()));
		fila.put("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()));
		fila.put("lineas[0].cantidad", "1");
		fila.put("lineas[0].pesoGramos", "6.2");
		fila.put("lineas[0].cargas", "2");
		fila.put("lineas[0].montoCentavos", "0");
		fila.put("lineas[0].descripcion", "Lavado de ropa 6.2 kg");

		// Al intentar agregar el domicilio, el panel pide los dos datos y no
		// calcula costo; el total sigue siendo solo el de las líneas.
		String panel = ejecutarVistaPrevia(fila, "clienteId", String.valueOf(sinDatos),
				"domicilio", "agregar", "km", "5");
		assertThat(panel).contains("Domicilio del cliente");
		assertThat(panel).contains("Teléfono del cliente (10 dígitos)");
		assertThat(panel).contains("Guardar datos del cliente");
		assertThat(panel).doesNotContain("Costo a cobrar: $81.00");
		assertThat(totalEn(panel)).isEqualTo("$124.00");

		// Sin cliente elegido el panel avisa primero (ADR-058).
		String sinCliente = ejecutarVistaPrevia(fila, "domicilio", "agregar", "km", "5");
		assertThat(sinCliente).contains("Elija un cliente para agregar el domicilio");
		assertThat(sinCliente).doesNotContain("Costo a cobrar: $81.00");
		assertThat(totalEn(sinCliente)).isEqualTo("$124.00");
	}

	@Test
	@Order(40)
	void completarLosDatosDelClienteDesdeElPanelCalculaElDomicilio() throws Exception {
		long sinDatos = clientes.crear("Cliente Por Completar", "", "", "", false,
				operador());
		String cliente = String.valueOf(sinDatos);
		Servicio lavado = servicio("LAVADO");
		Map<String, String> fila = new LinkedHashMap<>();
		fila.put("lineas[0].servicioId", String.valueOf(lavado.id()));
		fila.put("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()));
		fila.put("lineas[0].cantidad", "1");
		fila.put("lineas[0].pesoGramos", "6.2");
		fila.put("lineas[0].cargas", "2");
		fila.put("lineas[0].montoCentavos", "0");
		fila.put("lineas[0].descripcion", "Lavado de ropa 6.2 kg");

		// Teléfono inválido en el alta inline: error junto al campo, sin
		// costo y con el cliente intacto.
		String telefonoMalo = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", cliente)
				.param("domicilioKm", "5")
				.param("km", "5")
				.param("direccion", "Calle Nueva #9")
				.param("telefono", "555 000"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(telefonoMalo).contains("id=\"dato-cliente-telefono-error\"");
		assertThat(telefonoMalo)
			.contains("Escriba un teléfono de 10 dígitos, sin espacios ni símbolos.");
		assertThat(telefonoMalo).doesNotContain("Costo a cobrar: $81.00");
		Cliente intacto = clientes.porId(sinDatos);
		assertThat(intacto.direccion()).isEmpty();
		assertThat(intacto.telefono()).isEmpty();

		// Dirección vacía: el domicilio es lo que la entrega necesita.
		String sinDireccion = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", cliente)
				.param("domicilioKm", "5")
				.param("km", "5")
				.param("direccion", "  ")
				.param("telefono", "5551234567"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(sinDireccion).contains("id=\"dato-cliente-direccion-error\"");
		assertThat(clientes.porId(sinDatos).direccion()).isEmpty();

		// Con datos válidos se actualiza el cliente (auditoría) y el panel
		// vuelve con el costo; los km tecleados no se pierden. El número es
		// libre: los demás clientes de esta prueba ya usan el suyo.
		long editadosAntes = auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null,
				null);
		String listo = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", cliente)
				.param("domicilioKm", "5")
				.param("km", "5")
				.param("direccion", "Calle Nueva #9")
				.param("telefono", "5557000001"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		Cliente actualizado = clientes.porId(sinDatos);
		assertThat(actualizado.direccion()).isEqualTo("Calle Nueva #9");
		assertThat(actualizado.telefono()).isEqualTo("5557000001");
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null))
			.isEqualTo(editadosAntes + 1);
		assertThat(listo).contains("Costo a cobrar: $81.00");
		// Siempre editable tras guardar (defecto 1): el bloque permanece.
		assertThat(listo).contains("Guardar datos del cliente");
		assertThat(parametro(listo, "km")).isEqualTo("5");
		// La tarjeta de la orden se repinta por OOB con los datos nuevos.
		assertThat(listo).contains("hx-swap-oob", "Calle Nueva #9", "5557000001");

		// Con el cliente completo, el domicilio se agrega con su costo.
		String conDomicilio = ejecutarVistaPrevia(fila, "clienteId", cliente, "domicilio",
				"agregar", "km", "5");
		assertThat(conDomicilio).contains("<td>Servicio a domicilio</td>");
		assertThat(totalEn(conDomicilio)).isEqualTo("$205.00");
	}

	@Test
	@Order(41)
	void elAltaRapidaVaJuntoASuBotonYElBuscadorFueraDeLaNota() throws Exception {
		String html = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		int buscarForm = html.indexOf("id=\"form-buscar-cliente\"");
		int campoBuscar = html.indexOf("id=\"buscar-cliente\"");
		int cierreBuscar = html.indexOf("</form>", campoBuscar);
		int botonAlta = html.indexOf("Crear cliente nuevo");
		int altaRapida = html.indexOf("id=\"alta-rapida\"");
		int seleccionado = html.indexOf("id=\"cliente-seleccionado\"");
		int formOrden = html.indexOf("id=\"form-orden\"");

		// El alta rápida se despliega inmediatamente después de su botón y
		// antes de la forma de la nota: nunca al final de la página ni
		// debajo de la nota (ADR-058).
		assertThat(botonAlta).isPositive();
		assertThat(altaRapida).isGreaterThan(botonAlta).isLessThan(formOrden);
		// Y tampoco se anida en ninguna forma (la alta trae la suya).
		assertThat(altaRapida).isGreaterThan(cierreBuscar);

		// El buscador vive en SU propia forma y fuera de #form-orden: Enter
		// dispara la búsqueda por HTMX y nunca guarda la orden.
		assertThat(campoBuscar).isGreaterThan(buscarForm);
		assertThat(cierreBuscar).isPositive().isLessThan(formOrden);

		// La tarjeta con el oculto clienteId vive dentro de la forma de la
		// nota: el alta rápida la repinta por OOB y el id viaja al guardar.
		assertThat(seleccionado).isGreaterThan(formOrden);

		// El foco salta al primer servicio tras elegir o crear el cliente
		// (ADR-058); la lógica vive en lava.js.
		String js = mockMvc.perform(get("/js/lava.js")).andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(js).contains("#nivel1 button", "cliente-seleccionado",
				"htmx:oobAfterSwap");
	}

	@Test
	@Order(99)
	void laListaMuestraComoMaximoCincuentaOrdenes() throws Exception {
		for (int i = 0; i < 51; i++) {
			crearOrdenBasica();
		}

		String html = mockMvc.perform(get("/ordenes")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// El límite es50 filas, sin paginación (documentado en el servicio).
		Matcher enlaces = Pattern.compile("href=\"/ordenes/LAV-").matcher(html);
		int filas = 0;
		while (enlaces.find()) {
			filas++;
		}
		assertThat(filas).isEqualTo(50);
	}

	@Test
	@Order(100)
	void pulidoVisualLaListaYElDetalleMuestranLaInsigniaDelEstado() throws Exception {
		String folio = crearOrdenBasica();

		String lista = mockMvc.perform(get("/ordenes")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		// Insignia con clase propia del estado, marca y salto de contenido.
		// M2: exactamente un aria-current por pantalla, sin duplicar.
		assertThat(lista).contains("insignia insignia-recibida",
				"Saltar al contenido", "monograma", "tabla-scroll",
				"class=\"secundario\">Buscar");
		assertThat(contar(lista, "aria-current=\"page\"")).isEqualTo(1);

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(detalle).contains("folio-nota", "insignia insignia-recibida",
				"Cambiar a En proceso");
		assertThat(contar(detalle, "aria-current=\"page\"")).isEqualTo(1);

		String panel = mockMvc.perform(get("/")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(contar(panel, "aria-current=\"page\"")).isEqualTo(1);
		assertThat(detalle).doesNotContain("Cambiar a EN_PROCESO", ">IMPRESO<",
				">CLIENTE<");
	}

	@Test
	@Order(101)
	void pulidoVisualLaNuevaOrdenTieneUnSoloPrimarioEIndicadorHtmx() throws Exception {
		String html = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// «Guardar orden» es el único primario; nivel 1 grande e indicador.
		assertThat(contar(html, "class=\"primario\"")).isEqualTo(1);
		assertThat(html).contains("boton-grande", "id=\"indicador-calculando\"",
				"class=\"htmx-indicator\"", "Calculando…", "aria-expanded=\"false\"",
				"hx-indicator=\"#indicador-calculando\"");
		assertThat(contar(html, "aria-current=\"page\"")).isEqualTo(1);
		// H1: la región anunciadora existe una sola vez y FUERA del subárbol
		// #nota (antes de su etiqueta de apertura), para que el repinto
		// outerHTML no la destruya.
		assertThat(contar(html, "id=\"anuncio-nota\"")).isEqualTo(1);
		assertThat(html.indexOf("id=\"anuncio-nota\""))
			.as("la región vive antes/fuera de #nota")
			.isLessThan(html.indexOf("id=\"nota\""));
		assertThat(html).contains("aria-live=\"polite\"", "estado-nota");
	}

	@Test
	@Order(102)
	void pulidoVisualElAnuncioDeLaNotaDiceLoAgregadoYElTotal() throws Exception {
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		Servicio tenis = servicio("TENIS");
		String conTenis = agregarFila(nota, String.valueOf(tenis.id()),
				String.valueOf(variante(tenis, "Único").id()), null, null);
		assertThat(conTenis).contains("Se agregó Tenis. Total $100.00.");

		Servicio lavado = servicio("LAVADO");
		String conLavado = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "6.2", "2");
		assertThat(conLavado).contains("Se agregó otra carga de lavado de ropa. Total $124.00.");

		// Quitar también se anuncia, con el total ya recalculado en cero.
		var peticion = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("quitar", "0");
		camposDe(conTenis).forEach((nombre, valor) -> peticion.param(nombre, valor));
		String sinLinea = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(sinLinea).contains("Se quitó una línea. Total $0.00.");
	}

	@Test
	@Order(103)
	void pulidoVisualElAnuncioLlegaPorOobYLaRegionViveFueraDeLaNota() throws Exception {
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Servicio tenis = servicio("TENIS");
		String respuesta = agregarFila(nota, String.valueOf(tenis.id()),
				String.valueOf(variante(tenis, "Único").id()), null, null);

		// H1: el texto actualizado viaja OOB con el mismo id de la región
		// permanente, no dentro del fragmento #nota sustituido. Debe ser
		// innerHTML selectivo (muta el contenido), nunca outerHTML ("true"
		// reemplazaría el nodo aria-live y el anuncio no se garantizaría).
		assertThat(respuesta).contains("id=\"anuncio-nota\"");
		assertThat(respuesta).contains("hx-swap-oob=\"innerHTML:#anuncio-nota\"");
		assertThat(respuesta).doesNotContain("hx-swap-oob=\"true\"");
		assertThat(respuesta).contains("Se agregó Tenis. Total $100.00.");
		assertThat(contar(respuesta, "id=\"anuncio-nota\"")).isEqualTo(1);
	}

	@Test
	@Order(104)
	void pulidoVisualSinPesoNoHayAnuncioConTotalEnganoso() throws Exception {
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Servicio lavado = servicio("LAVADO");

		// L1: carga por kilo sin peso (y con peso inválido): lo agregado no
		// produce línea calculable, así que el anuncio con total se suprime.
		String sinPeso = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), null, null);
		assertThat(sinPeso).doesNotContain("Se agregó otra carga");
		assertThat(sinPeso).doesNotContain("Total $0.00.");

		String pesoInvalido = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "abc", "1");
		assertThat(pesoInvalido).doesNotContain("Se agregó otra carga");
	}

	@Test
	@Order(105)
	void tandaBLosChipsYPredicadosFiltranSinDuplicar() throws Exception {
		String basica = crearOrdenBasica();
		String costura = crearOrdenConCostura();
		Servicio secado = servicio("SECADO");
		String conSecado = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(secado.id(), variante(secado, "Normal").id(), 1, 0,
						1, "Secado (por pesar en seco)", null, 0, true)),
				null, null, operador());

		String porPesar = mockMvc.perform(get("/ordenes")
				.param("secadoPendiente", "true")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(porPesar).contains(conSecado);
		assertThat(porPesar).doesNotContain(basica);
		// Una sola fila (un solo enlace al detalle): el EXISTS no duplica.
		assertThat(contar(porPesar, "href=\"/ordenes/" + conSecado + "\"")).isEqualTo(1);

		String deCostura = mockMvc.perform(get("/ordenes")
				.param("costuraPendiente", "true")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(deCostura).contains(costura);
		assertThat(deCostura).doesNotContain(basica);

		// Combinación con estado: la de secado está Recibida, no En proceso.
		String combo = mockMvc.perform(get("/ordenes")
				.param("estado", "EN_PROCESO").param("secadoPendiente", "true")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(combo).doesNotContain(conSecado);

		// Combinación con texto del cliente.
		String conTexto = mockMvc.perform(get("/ordenes")
				.param("q", "Cliente de Prueba").param("secadoPendiente", "true")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(conTexto).contains(conSecado);

		// Los chips están en la pantalla con sus predicados.
		String lista = mockMvc.perform(get("/ordenes")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(lista).contains("chip-filtro", ">Hoy</a>", ">Recibidas</a>",
				">En proceso</a>", ">Listas</a>", ">Por pesar</a>", ">Costura pendiente</a>",
				"secadoPendiente=true", "costuraPendiente=true");
		String deHoy = mockMvc.perform(get("/ordenes").param("fecha", "2026-06-15")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(deHoy).contains(basica);
		// L1: con fecha=hoy el chip «Hoy» se marca activo (su clase va
		// justo antes del texto «Hoy»).
		assertThat(deHoy).contains("chip-filtro activo");
		assertThat(deHoy.indexOf("chip-filtro activo"))
			.isLessThan(deHoy.indexOf(">Hoy</a>"))
			.isEqualTo(deHoy.lastIndexOf("chip-filtro activo"));
	}

	@Test
	@Order(106)
	void tandaBProcesarDesdeLaFilaExitoYErroresVisibles() throws Exception {
		String basica = crearOrdenBasica();
		String lista = mockMvc.perform(get("/ordenes")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		// La fila RECIBIDA trae el botón; el folio aparece en su form.
		assertThat(lista).contains("action=\"/ordenes/" + basica + "/procesar\"",
				">Procesar</button>");

		MvcResult procesada = mockMvc.perform(post("/ordenes/" + basica + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("volver", "lista"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/ordenes"))
			.andReturn();
		assertThat(procesada.getFlashMap().get("avisoLista"))
			.as("aviso de éxito").isNotNull();
		assertThat(ordenes.porFolio(basica, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);

		// Ya no está Recibida: su fila deja de ofrecer Procesar.
		String trasProcesar = mockMvc.perform(get("/ordenes")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(trasProcesar).doesNotContain(
				"action=\"/ordenes/" + basica + "/procesar\"");

		// Costura pendiente: vuelve a la lista con el error visible.
		String costura = crearOrdenConCostura();
		MvcResult rechazada = mockMvc.perform(post("/ordenes/" + costura + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("volver", "lista"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrl("/ordenes"))
			.andReturn();
		assertThat(String.valueOf(rechazada.getFlashMap().get("errorLista")))
			.contains("líneas pendientes de autorización");
		assertThat(ordenes.porFolio(costura, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
		String listaConError = mockMvc.perform(get("/ordenes")
				.session((org.springframework.mock.web.MockHttpSession) rechazada.getRequest().getSession())
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(listaConError).contains("líneas pendientes de autorización");

		// Secado por pesar: procesar no se bloquea (bloquea LISTA, no EN_PROCESO).
		Servicio secado = servicio("SECADO");
		String conSecado = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(secado.id(), variante(secado, "Normal").id(), 1, 0,
						1, "Secado (por pesar en seco)", null, 0, true)),
				null, null, operador());
		mockMvc.perform(post("/ordenes/" + conSecado + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("volver", "lista"))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.porFolio(conSecado, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);
	}

	@Test
	@Order(107)
	void tandaBF10LaVistaPreviaNoPersisteNiConsumeFolio() throws Exception {
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Servicio lavado = servicio("LAVADO");
		String conLavado = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "6.2", "2");

		long ordenesAntes = contarOrdenes();
		int folioAntes = ultimoNumeroDeFolio();
		Long trabajosAntes = jdbc.sql("SELECT COUNT(*) FROM ticket_impresion")
			.query(Long.class).single();
		long auditoriaAntes = auditoria.contar(null, null, null, null, null);

		var peticion = post("/ordenes/vista-previa-ticket")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId));
		camposDe(conLavado).forEach((nombre, valor) -> peticion.param(nombre, valor));
		String previa = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Las tres copias, marcadas sin guardar, con folio placeholder.
		assertThat(previa).contains("Vista previa (sin guardar)", "SIN GUARDAR",
				"<h3>Cliente</h3>", "<h3>Control</h3>", "<h3>Canasta</h3>", "$124.00");
		assertThat(previa).doesNotContain("LAV-2026-");
		// Nada se persistió: ni orden, ni folio, ni trabajos, ni auditoría.
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
		assertThat(ultimoNumeroDeFolio()).isEqualTo(folioAntes);
		assertThat(jdbc.sql("SELECT COUNT(*) FROM ticket_impresion")
			.query(Long.class).single()).isEqualTo(trabajosAntes);
		assertThat(auditoria.contar(null, null, null, null, null))
			.as("la vista previa no mueve evento_auditoria")
			.isEqualTo(auditoriaAntes);

		// El diálogo y el botón viven en la pantalla de captura.
		assertThat(nota).contains("<dialog id=\"vista-previa-ticket\"",
				"id=\"boton-vista-previa\"");
		// F10 dibuja el barcode SVG del folio placeholder en las 3 copias.
		assertThat(contar(previa, "<svg")).isEqualTo(3);
		assertThat(previa).contains("ticket-barcode-svg", "<rect", "Folio: SIN GUARDAR");
	}

	@Test
	@Order(108)
	void tandaBElJsTraeF10YEscJerarquicoSinGuardar() throws Exception {
		String js = mockMvc.perform(get("/js/lava.js")).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		// F10 abre la vista previa y recuerda el foco; Esc cierra en orden.
		assertThat(js).contains("F10", "boton-vista-previa", "vista-previa-ticket",
				"showModal", "cerrarVistaPrevia");
		assertThat(js).contains("cerrarNivelServicio", "cerrarNivelGrupo",
				"cerrarPanelDomicilio", "Escape");
		// M1: el clic en el botón de vista previa también registra el foco,
		// igual que F10. L4: abrir nivel 1 fija el nivel en 1 (sin desync).
		assertThat(js).contains("boton.id === 'boton-vista-previa'",
				"focoVistaPrevia = boton", "nivelAbierto = 1;", "abridorNivel3 = null;");
		assertThat(js).doesNotContain("Math.max(nivelAbierto, 1)");
		int nivelServicio = js.indexOf("cerrarNivelServicio();", js.indexOf("Escape"));
		int nivelGrupo = js.indexOf("cerrarNivelGrupo();", js.indexOf("Escape"));
		int domicilio = js.indexOf("cerrarPanelDomicilio();", js.indexOf("Escape"));
		assertThat(nivelServicio).isPositive()
			.isLessThan(nivelGrupo)
			.isLessThan(domicilio);
	}

	@Test
	@Order(109)
	void tandaBLosTresPostNuevosRechazanSoporteYSinCsrfSinEfecto() throws Exception {
		String folio = crearOrdenBasica();
		Long trabajosAntes = jdbc.sql("SELECT COUNT(*) FROM ticket_impresion")
			.query(Long.class).single();

		// Vista previa F10: Soporte y sin token → 403.
		mockMvc.perform(post("/ordenes/vista-previa-ticket")
				.with(user("soporte.uno").roles("SOPORTE")).with(csrf())
				.param("clienteId", String.valueOf(clienteId)))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/vista-previa-ticket")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("clienteId", String.valueOf(clienteId)))
			.andExpect(status().isForbidden());

		// Reimpresión completa: Soporte y sin token → 403, sin trabajos nuevos.
		mockMvc.perform(post("/ordenes/" + folio + "/tickets/reimprimir-todos")
				.with(user("soporte.uno").roles("SOPORTE")).with(csrf()))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/tickets/reimprimir-todos")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());

		// Procesar desde lista: Soporte y sin token → 403, estado intacto.
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("soporte.uno").roles("SOPORTE")).with(csrf())
				.param("volver", "lista"))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("volver", "lista"))
			.andExpect(status().isForbidden());

		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(jdbc.sql("SELECT COUNT(*) FROM ticket_impresion")
			.query(Long.class).single()).isEqualTo(trabajosAntes);
	}

	@Test
	@Order(110)
	void tandaBUnSecadoCanceladoNoApareceConElChipPorPesar() throws Exception {
		Servicio secado = servicio("SECADO");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(secado.id(), variante(secado, "Normal").id(), 1, 0,
						1, "Secado (por pesar en seco)", null, 0, true)),
				null, null, operador());

		String viva = mockMvc.perform(get("/ordenes")
				.param("secadoPendiente", "true")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(viva).contains(folio);

		// L2: ya cancelada, el predicado de secado deja de contar/mostrarla.
		ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "motivo de prueba",
				administrador());
		String cancelada = mockMvc.perform(get("/ordenes")
				.param("secadoPendiente", "true")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(cancelada).doesNotContain(folio);
	}

	@Test
	@Order(111)
	void tandaBElClienteCompletoCorrigeDomicilioYTelefonoDesdeElPanel() throws Exception {
		// Defecto 1: con cliente ya completo, el panel siempre muestra los
		// campos precargados y permite corregirlos sin salir a Clientes.
		long completo = clientes.crear("Cliente Completo Panel", "5556000111",
				"Calle Original #1", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		Map<String, String> fila = new LinkedHashMap<>();
		fila.put("lineas[0].servicioId", String.valueOf(lavado.id()));
		fila.put("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()));
		fila.put("lineas[0].cantidad", "1");
		fila.put("lineas[0].pesoGramos", "6.2");
		fila.put("lineas[0].cargas", "2");
		fila.put("lineas[0].montoCentavos", "0");
		fila.put("lineas[0].descripcion", "Lavado de ropa 6.2 kg");

		String panel = ejecutarVistaPrevia(fila, "clienteId", String.valueOf(completo),
				"domicilio", "agregar", "km", "5");
		assertThat(panel).contains("Domicilio del cliente", "Calle Original #1",
				"Teléfono del cliente (10 dígitos)", "5556000111",
				"Guardar datos del cliente", "Costo a cobrar: $81.00");

		// Teléfono inválido en ese guardado: no altera al cliente.
		long editadosAntes = auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null);
		String invalido = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("clienteId", String.valueOf(completo))
				.param("km", "5").param("domicilioModo", "COMPLETO")
				.param("direccion", "Calle Mala #0").param("telefono", "123"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(invalido).contains("10 dígitos");
		assertThat(clientes.porId(completo).direccion()).isEqualTo("Calle Original #1");
		assertThat(clientes.porId(completo).telefono()).isEqualTo("5556000111");
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null))
			.isEqualTo(editadosAntes);

		// Corrección válida: persiste (con auditoría), conserva km/modo y el
		// costo se calcula; el ticket CONTROL refleja el dato nuevo.
		String guardado = mockMvc.perform(post("/ordenes/domicilio/cliente")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("clienteId", String.valueOf(completo))
				.param("km", "5").param("domicilioModo", "COMPLETO")
				.param("domicilioKm", "5")
				.param("direccion", "Calle Corregida #9")
				.param("telefono", "5556000222"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(guardado).contains("Costo a cobrar: $81.00", "Calle Corregida #9");
		assertThat(clientes.porId(completo).direccion()).isEqualTo("Calle Corregida #9");
		assertThat(clientes.porId(completo).telefono()).isEqualTo("5556000222");
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null))
			.isEqualTo(editadosAntes + 1);

		String folio = ordenes.crear(completo,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
						6200, 2, "Lavado de ropa 6.2 kg")),
				null, null, 5000L, com.lavacontrol.order.ModoDomicilio.COMPLETO, operador());
		ordenes.reimprimirTicket(folio, com.lavacontrol.ticket.TicketCopy.CONTROL, operador());
		var doc = documentosTicket.documentoPorFolio(folio);
		String control = new com.lavacontrol.ticket.TicketRenderer(48)
			.texto(doc, com.lavacontrol.ticket.TicketCopy.CONTROL);
		assertThat(control).contains("Domicilio: Calle Corregida #9", "Tel: 5556000222",
				"Servicio a domicilio", "$81.00");
	}

	@Test
	@Order(112)
	void fase2LaCapturaTraeSeccionPagoConCambioEnVivo() throws Exception {
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(nota).contains("id=\"pago-recibido\"", "id=\"pago-metodo\"",
				"id=\"boton-pago-total\"", "id=\"resumen-pago\"", "Monto recibido ($)");
		assertThat(nota).doesNotContain("pago-monto", "pago-referencia",
				"Monto pagado ahora", "Referencia (tarjeta");

		Servicio lavado = servicio("LAVADO");
		String conLavado = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "6.2", "2");

		// En vivo vía vista previa: recibido 60 en efectivo → anticipo 60, saldo 64.
		var peticion = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("pagoMetodo", "EFECTIVO")
			.param("pagoRecibido", "60");
		camposDe(conLavado).forEach((nombre, valor) -> peticion.param(nombre, valor));
		String repinta = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(repinta).contains("hx-swap-oob=\"innerHTML:#resumen-pago\"",
				"Anticipo:", "$60.00", "Cambio:", "$0.00", "Saldo:", "$64.00");

		// Al guardar, el anticipo y el saldo quedan en la orden.
		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("pagoMetodo", "EFECTIVO")
			.param("pagoRecibido", "60");
		camposDe(conLavado).forEach((nombre, valor) -> guardar.param(nombre, valor));
		MvcResult guardada = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andReturn();
		String folio = folioDe(guardada.getResponse().getRedirectedUrl());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.anticipo().centavos()).isEqualTo(6000);
		assertThat(orden.saldo().centavos()).isEqualTo(6400);

		String js = mockMvc.perform(get("/js/lava.js")).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertThat(js).contains("boton-pago-total", ".total-caja span");
	}

	@Test
	@Order(113)
	void fase2ElDetalleRegistraPagosSobreElSaldo() throws Exception {
		String folio = crearOrdenBasica();

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(detalle).contains("Anticipo:", "Saldo:", "$124.00", "Registrar pago",
				"action=\"/ordenes/" + folio + "/pagos\"");

		mockMvc.perform(post("/ordenes/" + folio + "/pagos")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("pagoMetodo", "EFECTIVO")
				.param("pagoRecibido", "60"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=pagoRegistrado"));
		Orden trasPago = ordenes.porFolio(folio, operador());
		assertThat(trasPago.anticipo().centavos()).isEqualTo(6000);
		assertThat(trasPago.saldo().centavos()).isEqualTo(6400);

		String detalleTrasPago = mockMvc.perform(
				get("/ordenes/" + folio + "?aviso=pagoRegistrado")
					.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(detalleTrasPago).contains("Se registró el pago.", "$60.00", "Efectivo",
				"$64.00");

		// Exceder el saldo se rechaza visible y sin tocar la orden.
		mockMvc.perform(post("/ordenes/" + folio + "/pagos")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("pagoMetodo", "TARJETA")
				.param("pagoRecibido", "999"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("no puede superar el saldo")));
		assertThat(ordenes.porFolio(folio, operador()).saldo().centavos()).isEqualTo(6400);

		// Roles/CSRF del endpoint nuevo.
		mockMvc.perform(post("/ordenes/" + folio + "/pagos")
				.with(user("soporte.uno").roles("SOPORTE")).with(csrf())
				.param("pagoMetodo", "EFECTIVO")
				.param("pagoRecibido", "10"))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/pagos")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("pagoMetodo", "EFECTIVO")
				.param("pagoRecibido", "10"))
			.andExpect(status().isForbidden());
		assertThat(ordenes.porFolio(folio, operador()).saldo().centavos()).isEqualTo(6400);
	}

	@Test
	@Order(114)
	void fase2F10ConPagoTotalElMiercolesReflejaPromoSinPersistir() throws Exception {
		// Miércoles 17/06/2026 12:00 en la zona del negocio.
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-17T18:00:00Z"));
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Servicio lavado = servicio("LAVADO");
		String conLavado = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "6.2", "2");
		long ordenesAntes = contarOrdenes();

		var peticion = post("/ordenes/vista-previa-ticket")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("pagoMetodo", "EFECTIVO")
			.param("pagoRecibido", "120");
		camposDe(conLavado).forEach((nombre, valor) -> peticion.param(nombre, valor));
		String previa = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		assertThat(previa).contains("Folio: SIN GUARDAR", "Promoción miércoles", "-$12.40",
				"Anticipo: $111.60", "Saldo: $0.00", "PAGADO", "$111.60");
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	@Test
	@Order(115)
	void fase2LaEdicionDelJuevesConservaPromoYAnticipoEnNotaResumenYF10() throws Exception {
		// Miércoles: alta con promo y pago total anticipado.
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-17T18:00:00Z"));
		Servicio lavadoSvc = servicio("LAVADO");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavadoSvc.id(), variante(lavadoSvc, "Normal").id(),
						1, 6200, 2, "Lavado de ropa 6.2 kg")),
				null, null, null, null,
				new com.lavacontrol.order.PagoSolicitado(
						com.lavacontrol.order.MetodoPago.EFECTIVO, new Dinero(11160)),
				operador());
		assertThat(ordenes.porFolio(folio, operador()).ahorro().centavos()).isEqualTo(1240);

		// Jueves: la edición muestra el total con promo y el saldo ya pagado.
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
		String editar = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(editar).contains("$111.60", "Promoción miércoles", "-$12.40",
				"Saldo:", "$0.00", "PAGADO");

		// El repinto de la nota en edición conserva promo y saldo 0.
		Map<String, String> campos = camposDe(editar);
		var peticion = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("folio", folio)
			.param("clienteId", String.valueOf(clienteId));
		campos.forEach((nombre, valor) -> peticion.param(nombre, valor));
		String repinta = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(repinta).contains("$111.60", "Promoción miércoles", "Saldo:", "$0.00");

		// F10 en edición: anticipo previo sumado (sin pago nuevo) y promo.
		var peticionF10 = post("/ordenes/vista-previa-ticket")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("folio", folio)
			.param("clienteId", String.valueOf(clienteId));
		campos.forEach((nombre, valor) -> peticionF10.param(nombre, valor));
		String previa = mockMvc.perform(peticionF10)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(previa).contains("Promoción miércoles", "-$12.40", "Anticipo: $111.60",
				"Saldo: $0.00", "PAGADO", "Folio: SIN GUARDAR");

		// Lo que se guarda coincide con lo mostrado.
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf());
		campos.forEach((nombre, valor) -> guardar.param(nombre, valor));
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));
		Orden guardada = ordenes.porFolio(folio, operador());
		assertThat(guardada.promocionId()).isNotNull();
		assertThat(guardada.ahorro().centavos()).isEqualTo(1240);
		assertThat(guardada.total().centavos()).isEqualTo(11160);
		assertThat(guardada.anticipo().centavos()).isEqualTo(11160);
		assertThat(guardada.saldo().centavos()).isZero();
	}

	@Test
	@Order(116)
	void fase2ElDetalleCanceladoNoOfreceRegistrarPago() throws Exception {
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "motivo de prueba",
				administrador());

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(detalle).doesNotContain("action=\"/ordenes/" + folio + "/pagos\"",
				">Registrar pago</button>");

		mockMvc.perform(post("/ordenes/" + folio + "/pagos")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("pagoMetodo", "EFECTIVO")
				.param("pagoRecibido", "10"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("cancelada")));
		assertThat(ordenes.pagosDe(folio, operador())).isEmpty();
	}

	@Test
	@Order(117)
	void fase2TarjetaEnCapturaEsPagoTotalSinRecibidoNiCambio() throws Exception {
		String nota = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Servicio lavado = servicio("LAVADO");
		String conLavado = agregarFila(nota, String.valueOf(lavado.id()),
				String.valueOf(variante(lavado, "Normal").id()), "6.2", "2");

		var peticion = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("pagoMetodo", "TARJETA");
		camposDe(conLavado).forEach((nombre, valor) -> peticion.param(nombre, valor));
		String repinta = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		// Tarjeta = pago total en servidor: saldo 0 y PAGADO, sin cambio.
		assertThat(repinta).contains("Saldo:", "$0.00", "PAGADO")
			.doesNotContain("Cambio:");

		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("pagoMetodo", "TARJETA");
		camposDe(conLavado).forEach((nombre, valor) -> guardar.param(nombre, valor));
		MvcResult guardada = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andReturn();
		String folio = folioDe(guardada.getResponse().getRedirectedUrl());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.anticipo().centavos()).isEqualTo(12400);
		assertThat(orden.saldo().centavos()).isZero();
		assertThat(ordenes.pagosDe(folio, operador())).singleElement().satisfies(p -> {
			assertThat(p.metodo()).isEqualTo(com.lavacontrol.order.MetodoPago.TARJETA);
			assertThat(p.recibido()).isNull();
			assertThat(p.cambio()).isNull();
		});
	}

	@Test
	@Order(118)
	void fase2EntregarBloqueaConSaldoYConfirmaSiEstaPagada() throws Exception {
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		// Anticipo parcial: la lista muestra Pendiente ($saldo).
		ordenes.registrarPago(folio, new com.lavacontrol.order.PagoSolicitado(
				com.lavacontrol.order.MetodoPago.EFECTIVO, new Dinero(5000)), operador());
		String lista = mockMvc.perform(get("/ordenes").param("folio", folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(lista).contains("Pendiente de Pagar ($74.00)");

		// Con saldo: Entregar alerta bloqueando (rojo de error, L2) y no transita.
		mockMvc.perform(post("/ordenes/" + folio + "/entregar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"Esta nota tiene un saldo pendiente de $74.00. Regístrelo antes de entregar.")))
			.andExpect(content().string(containsString("aviso aviso-error\" role=\"alert\"")))
			.andExpect(content().string(not(containsString("aviso-exito"))))
			.andExpect(content().string(containsString("Registrar pago")));
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.LISTA);

		// Se paga el resto: Pagada en lista y detalle.
		ordenes.registrarPago(folio, new com.lavacontrol.order.PagoSolicitado(
				com.lavacontrol.order.MetodoPago.TARJETA, new Dinero(7400)), operador());
		String listaPagada = mockMvc.perform(get("/ordenes").param("folio", folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(listaPagada).contains("Pagada");

		// Sin confirmar todavía no transita; pide confirmación.
		mockMvc.perform(post("/ordenes/" + folio + "/entregar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf()))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(
					"Orden pagada. ¿Desea marcarla como entregada?")));
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.LISTA);

		// Confirmada: transita a ENTREGADA con aviso.
		mockMvc.perform(post("/ordenes/" + folio + "/entregar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("confirmar", "true"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=entregada"));
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.ENTREGADA);
		String detalle = mockMvc.perform(get("/ordenes/" + folio + "?aviso=entregada")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(detalle).contains("se entregó correctamente", "Pagada");
	}

	@Test
	@Order(119)
	void fase2LaNuevaOrdenPrecargaLaFechaPorDefecto() throws Exception {
		// Martes 15/12/2026 10:00 (zona del negocio) → miércoles 16.
		when(reloj.ahora()).thenReturn(java.time.Instant.parse("2026-12-15T16:00:00Z"));
		String html = mockMvc.perform(get("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(html).contains("value=\"2026-12-16\"");
	}

	@Test
	@Order(120)
	void fase2RegistrarPagoSobreSaldoCeroPorPostDirectoResponde422() throws Exception {
		// L1: orden ya pagada (saldo 0) — el POST directo (sin form visible)
		// se rechaza limpio, sin crear pago.
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(servicio("LAVADO").id(),
						variante(servicio("LAVADO"), "Normal").id(), 1, 6200, 2,
						"Lavado de ropa 6.2 kg")),
				null, null, null, null,
				new com.lavacontrol.order.PagoSolicitado(
						com.lavacontrol.order.MetodoPago.TARJETA, null),
				operador());
		mockMvc.perform(post("/ordenes/" + folio + "/pagos")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("pagoMetodo", "EFECTIVO").param("pagoRecibido", "10"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("La orden ya está pagada.")));
		assertThat(ordenes.pagosDe(folio, operador())).hasSize(1);
	}

	@Test
	@Order(121)
	void escaneoBuscaPorFolioYAvanzaServicios() throws Exception {
		String folio = crearOrdenBasica();

		// La pantalla trae el campo de escaneo con autofocus.
		String pantalla = mockMvc.perform(get("/ordenes/actualizar-estado")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Escanee o escriba el folio")))
			.andExpect(content().string(containsString("autofocus")))
			.andReturn().getResponse().getContentAsString();
		assertThat(pantalla).contains("Actualizar estado");

		// Soporte no entra (403).
		mockMvc.perform(get("/ordenes/actualizar-estado")
				.with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());

		// Folio inexistente: error claro, sin tarjeta.
		mockMvc.perform(post("/ordenes/actualizar-estado/buscar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("folio", "LAV-2026-999999"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("No se encontró una orden")))
			.andExpect(content().string(not(containsString("Avanzar a"))));

		// Encontrada: tarjeta con folio grande, pago y servicios con avance.
		// Sin pago registrado la insignia es Pendiente de Pagar con el saldo.
		mockMvc.perform(post("/ordenes/actualizar-estado/buscar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
				.param("folio", folio))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(folio)))
			.andExpect(content().string(containsString("Cliente de Prueba")))
			.andExpect(content().string(containsString("Pendiente de Pagar ($124.00)")))
			.andExpect(content().string(containsString("Avanzar a En proceso")))
			.andExpect(content().string(containsString("Avanzar todos")));

		// POST avanzar sin CSRF → 403 y sin cambio.
		mockMvc.perform(post("/ordenes/" + folio + "/items/1/avanzar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).estado())
			.isEqualTo(com.lavacontrol.order.EstadoServicio.RECIBIDO);

		// POST avanzar con CSRF (el escáner teclea y Enter ya buscó).
		mockMvc.perform(post("/ordenes/" + folio + "/items/1/avanzar")
				.with(user("operadora.uno").roles("OPERADOR")).with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/actualizar-estado?folio=" + folio));
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).estado())
			.isEqualTo(com.lavacontrol.order.EstadoServicio.EN_PROCESO);

		String tarjeta = mockMvc.perform(get("/ordenes/actualizar-estado")
				.param("folio", folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(tarjeta).contains("Avanzar a Completado");

		// L1: en folios terminales la tarjeta no ofrece «Avanzar todos».
		String cancelada = crearOrdenBasica();
		ordenes.cambiarEstado(cancelada, EstadoOrden.CANCELADA, "motivo de prueba",
				administrador());
		String tarjetaCancelada = mockMvc.perform(get("/ordenes/actualizar-estado")
				.param("folio", cancelada)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(tarjetaCancelada).contains(cancelada)
			.doesNotContain(">Avanzar todos</button>");

		String entregada = crearOrdenBasica();
		ordenes.cambiarEstado(entregada, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(entregada, EstadoOrden.LISTA, null, operador());
		ordenes.registrarPago(entregada, new com.lavacontrol.order.PagoSolicitado(
				com.lavacontrol.order.MetodoPago.TARJETA, new Dinero(12400)), operador());
		ordenes.cambiarEstado(entregada, EstadoOrden.ENTREGADA, null, operador());
		String tarjetaEntregada = mockMvc.perform(get("/ordenes/actualizar-estado")
				.param("folio", entregada)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(tarjetaEntregada).contains(entregada)
			.doesNotContain(">Avanzar todos</button>");
	}

	@Test
	@Order(122)
	void detalleMuestraHistorialCronologicoYPagoSiempreVisible() throws Exception {
		String folio = crearOrdenBasica();
		ordenes.avanzarItem(folio, 1, operador());
		ordenes.registrarPago(folio, new com.lavacontrol.order.PagoSolicitado(
				com.lavacontrol.order.MetodoPago.EFECTIVO, new Dinero(5000)), operador());

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		// Insignia de pago siempre visible y estado por servicio.
		assertThat(detalle).contains("Pendiente de Pagar ($74.00)", "Historial",
				"Pago registrado", "Estado de servicio", "Orden creada");
		// Orden cronológico inverso: el pago va antes que la creación.
		assertThat(detalle.indexOf("Pago registrado"))
			.isLessThan(detalle.indexOf("Orden creada"));
		// Sin hashes ni tecnicismos en el historial visible.
		assertThat(detalle).doesNotContain("sha256", "hash");
	}

	// ------------------------------------------------------------- apoyo

	/** El preview del costo de domicilio para unos km (ADR-055 y ADR-058). */
	private String previewDomicilio(String clienteId, String km, String modo)
			throws Exception {
		var peticion = get("/ordenes/domicilio").param("km", km)
			.param("clienteId", clienteId)
			.with(user("operadora.uno").roles("OPERADOR"));
		if (modo != null) {
			peticion.param("domicilioModo", modo);
		}
		return mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	/** Vista previa con una fila fija y pares nombre=valor de la acción. */
	private String ejecutarVistaPrevia(Map<String, String> fila, String... params)
			throws Exception {
		var peticion = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (int i = 0; i < params.length; i += 2) {
			peticion.param(params[i], params[i + 1]);
		}
		fila.forEach((nombre, valor) -> peticion.param(nombre, valor));
		return mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	private String crearOrdenBasica() {
		Servicio lavado = servicio("LAVADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(),
						variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado de ropa 6.2 kg")),
				null, null, operador());
	}

	private String crearOrdenConCostura() {
		Servicio costura = servicio("COSTURA");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1,
						"Ajuste de falda", null, 15000)),
				null, null, operador());
	}

	private long contarOrdenes() {
		return jdbc.sql("SELECT COUNT(*) FROM orden").query(Long.class).single();
	}

	/** El último número de folio asignado en2026 (§8): un rechazo no lo gasta. */
	private int ultimoNumeroDeFolio() {
		return jdbc.sql("SELECT ultimo_numero FROM secuencia_folio WHERE anio = 2026")
			.query(Integer.class)
			.optional()
			.orElse(0);
	}

	private static String folioDe(String url) {
		return url.substring("/ordenes/".length(), url.indexOf('?'));
	}

	/**
	 * Lee un campo renderizado en una respuesta HTML: es lo que el navegador
	 * reenviaría tal cual al guardar, así el round-trip se prueba con los
	 * ocultos que produce el servidor y no con parámetros escritos a mano.
	 * Busca la etiqueta completa para no depender del orden de los atributos.
	 */
	private static String parametro(String html, String nombre) {
		Matcher etiqueta = Pattern
			.compile("<input[^>]*name=\"" + Pattern.quote(nombre) + "\"[^>]*>")
			.matcher(html);
		assertThat(etiqueta.find())
			.as("el campo %s viene renderizado en la respuesta", nombre)
			.isTrue();
		Matcher valor = Pattern.compile("value=\"([^\"]*)\"").matcher(etiqueta.group());
		assertThat(valor.find())
			.as("el campo %s trae su value", nombre)
			.isTrue();
		return valor.group(1);
	}

	/** El valor de la etiqueta de un campo, o {@code null} si no lo trae. */
	private static String valorDe(String etiqueta) {
		Matcher valor = Pattern.compile("value=\"([^\"]*)\"").matcher(etiqueta);
		return valor.find() ? valor.group(1) : null;
	}

	/** La etiqueta completa de un campo, o {@code null} si no está. */
	private static String etiquetaDe(String html, String nombre) {
		Matcher etiqueta = Pattern
			.compile("<input[^>]*name=\"" + Pattern.quote(nombre) + "\"[^>]*>")
			.matcher(html);
		return etiqueta.find() ? etiqueta.group() : null;
	}

	/**
	 * Agrega una fila con el botón del catálogo —servicio y variante, con
	 * kilos y cargas opcionales— reenviando la nota actual, y devuelve la
	 * repintada (round-trip desde el HTML renderizado, ADR-055).
	 */
	private String agregarFila(String htmlActual, String servicioId, String varianteId,
			String peso, String cargas) throws Exception {
		Map<String, String> parametros = new LinkedHashMap<>();
		parametros.put("agregar", servicioId);
		parametros.put("variante", varianteId);
		if (peso != null) {
			parametros.put("peso", peso);
		}
		if (cargas != null) {
			parametros.put("cargas", cargas);
		}
		return agregarFilaCon(htmlActual, parametros);
	}

	/** Igual, con el panel de precio variable (concepto y costo). */
	private String agregarFilaVariable(String htmlActual, String servicioId, String concepto,
			String costo) throws Exception {
		Map<String, String> parametros = new LinkedHashMap<>();
		parametros.put("agregar", servicioId);
		parametros.put("concepto", concepto);
		parametros.put("costo", costo);
		return agregarFilaCon(htmlActual, parametros);
	}

	private String agregarFilaCon(String htmlActual, Map<String, String> parametros)
			throws Exception {
		var agregar = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		parametros.forEach((nombre, valor) -> agregar.param(nombre, valor));
		camposDe(htmlActual).forEach((nombre, valor) -> agregar.param(nombre, valor));
		return mockMvc.perform(agregar)
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	/**
	 * Todos los campos de todas las filas de la matriz, tal como los renderizó
	 * el servidor: es lo que el navegador reenviaría al guardar.
	 */
	private static Map<String, String> camposDe(String html) {
		Map<String, String> campos = new LinkedHashMap<>();
		for (int fila = 0; fila < 1000; fila++) {
			String servicioId = "lineas[" + fila + "].servicioId";
			if (etiquetaDe(html, servicioId) == null) {
				break;
			}
			for (String campo : CAMPOS_LINEA) {
				String nombre = "lineas[" + fila + "]." + campo;
				String valor = valorDe(etiquetaDe(html, nombre));
				campos.put(nombre, valor == null ? "" : valor);
			}
		}
		return campos;
	}

	/** Cuántas veces aparece una aguja en el texto. */
	private static int contar(String texto, String aguja) {
		int total = 0;
		for (int i = texto.indexOf(aguja); i >= 0; i = texto.indexOf(aguja, i + aguja.length())) {
			total++;
		}
		return total;
	}

	/** El total que muestra un fragmento o una página, tal cual. */
	private static String totalEn(String html) {
		Matcher coincidencia = Pattern
			.compile("<strong>Total</strong>\\s*<span>([^<]+)</span>")
			.matcher(html);
		assertThat(coincidencia.find()).as("la página muestra el total").isTrue();
		return coincidencia.group(1);
	}

	/** El número del folio {@code LAV-AAAA-000001}. */
	private static int numeroDeFolio(String folio) {
		return Integer.parseInt(folio.substring(folio.lastIndexOf('-') + 1));
	}

	private Servicio servicio(String codigo) {
		return catalogo.todos().stream()
			.filter(servicio -> servicio.codigo().equals(codigo))
			.findFirst()
			.orElseThrow();
	}

	private static VarianteServicio variante(Servicio servicio, String nombre) {
		return servicio.variantes().stream()
			.filter(variante -> variante.nombre().equals(nombre))
			.findFirst()
			.orElseThrow();
	}

	private Usuario operador() {
		return usuarios.porId(operadorId).orElseThrow();
	}

	private Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

}
