package com.lavacontrol.order.web;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.catalogo.AltaServicio;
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
import com.lavacontrol.order.Orden;
import com.lavacontrol.order.OrdenCalculada;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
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
			clienteId = clientes.crear("Cliente de Prueba", "555 123 4567", "", "", false,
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
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("servicioId", String.valueOf(servicio("LAVADO").id()))
				.param("peso", "6.2"))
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
	void losCamposDeLaLineaCambiaSegunElTipoDeServicio() throws Exception {
		Servicio lavado = servicio("LAVADO");
		mockMvc.perform(get("/ordenes/nueva/campos")
				.param("servicioId", String.valueOf(lavado.id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("name=\"peso\"")))
			.andExpect(content().string(containsString("Mínimo 5 kg")))
			.andExpect(content().string(containsString("name=\"cargas\"")));

		Servicio costura = servicio("COSTURA");
		mockMvc.perform(get("/ordenes/nueva/campos")
				.param("servicioId", String.valueOf(costura.id()))
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("name=\"monto\"")))
			.andExpect(content().string(containsString("name=\"descripcion\"")))
			.andExpect(content().string(not(containsString("name=\"peso\""))));

		mockMvc.perform(get("/ordenes/nueva/campos")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("id=\"campos-linea\"")));
	}

	@Test
	@Order(5)
	void agregarLineaCalculaElTotalEnServidor() throws Exception {
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");

		String respuesta = mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(lavado.id()))
				.param("varianteId", String.valueOf(normal.id()))
				.param("peso", "6.2")
				.param("cargas", "2"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Lavado de ropa 6.2 kg")))
			.andExpect(content().string(containsString("$124.00")))
			.andExpect(content().string(containsString("IVA incluido 16%")))
			.andReturn().getResponse().getContentAsString();

		// La fila repintada trae los ocultos que «Guardar» reenviará.
		assertThat(respuesta).contains("name=\"lineas[0].servicioId\"");
		assertThat(respuesta).contains("value=\"" + lavado.id() + "\"");

		// El dominio rechaza 0 kg en la propia zona, sin JS y sin guardar.
		// El formulario siempre envía cargas (default 1), como en el navegador.
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(lavado.id()))
				.param("varianteId", String.valueOf(normal.id()))
				.param("peso", "0")
				.param("cargas", "1"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("peso mayor que cero")))
			.andExpect(content().string(not(containsString("Lavado de ropa 0 kg"))));

		// Texto no numérico en el campo de peso.
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(lavado.id()))
				.param("varianteId", String.valueOf(normal.id()))
				.param("peso", "seis")
				.param("cargas", "1"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El peso debe ser un número")));

		// Un servicio inexistente también se repinta en la zona (200), no se
		// pierde en un 404 que HTMX no intercambia.
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", "999999")
				.param("peso", "6.2"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("Servicio no encontrado")));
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
				.param("lineas[0].pesoGramos", "6200")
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
	void guardarConLineasInvalidasResponde422SinCrearOrden() throws Exception {
		long ordenesAntes = contarOrdenes();
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");

		// 0 kg: lo rechaza el dominio, no el navegador.
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(normal.id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "0")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].descripcion", "Lavado"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("peso mayor que cero")));

		// Costura sin monto.
		Servicio costura = servicio("COSTURA");
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(costura.id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "0")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].descripcion", "Ajuste"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("monto capturado")));

		// Un monto con más de 2 decimales no se redondea en silencio.
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(costura.id()))
				.param("monto", "150.005")
				.param("descripcion", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("máximo 2 decimales")));

		// Línea malformada sin servicio: regla de validación (422), nunca 404.
		mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6200")
				.param("lineas[0].cargas", "1")
				.param("lineas[0].descripcion", "Sin servicio"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString("debe indicar un servicio")));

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
		long bajaId = clientes.crear("Cliente Baja Web", "555 987 6543", "", "", false,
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
			.andExpect(content().string(not(containsString("Cambiar a EN_PROCESO"))));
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
			.andExpect(content().string(containsString("La orden pasó a EN_PROCESO")));

		mockMvc.perform(post("/ordenes/" + folio + "/lista")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=lista"));
		mockMvc.perform(get("/ordenes/" + folio + "?aviso=lista").with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString("La orden cambió a LISTA")));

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
			.andExpect(content().string(containsString("Cambiar a EN_PROCESO")))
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
			.andExpect(content().string(not(containsString("Cambiar a EN_PROCESO"))));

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

		long otroId = clientes.crear("Otro Cliente", "555 987 6543", "", "", false, operador());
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
	void elDetalleNoMuestraCamposDeFaseDosNiBotonEntregada() throws Exception {
		String folio = crearOrdenBasica();

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString("Anticipo"))))
			.andExpect(content().string(not(containsString("Saldo"))))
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
				.param("telefono", "555 111 2222"))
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
		Servicio lavado = servicio("LAVADO");
		MvcResult guardado = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId))
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6200")
				.param("lineas[0].cargas", "2")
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
	void laNotaSeConservaConLosOcultosRenderizadosYSoloGuardaDosLineas() throws Exception {
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");

		// 1) Agregar la primera línea: la respuesta trae los ocultos de la fila.
		String primera = mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(lavado.id()))
				.param("varianteId", String.valueOf(normal.id()))
				.param("peso", "6.2")
				.param("cargas", "2"))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(primera).contains("name=\"lineas[0].servicioId\"");
		assertThat(primera).contains("value=\"" + lavado.id() + "\"");

		// 2) Agregar la segunda línea ENVIANDO los ocultos que renderizó el
		//    servidor, como haría el navegador tras «Agregar línea».
		Servicio tenis = servicio("TENIS");
		var segunda = post("/ordenes/nueva/lineas")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			segunda.param(nombre, parametro(primera, nombre));
		}
		segunda.param("servicioId", String.valueOf(tenis.id()))
			.param("varianteId", String.valueOf(variante(tenis, "Único").id()))
			.param("cantidad", "2");
		String completa = mockMvc.perform(segunda)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Ambas filas, con sus ocultos, y el resumen de las dos.
		assertThat(completa).contains("name=\"lineas[0].servicioId\"");
		assertThat(completa).contains("name=\"lineas[1].servicioId\"");
		assertThat(completa).contains("$324.00");

		// 3) Guardar reenviando TODO lo que el servidor renderizó.
		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(clienteId));
		for (int fila = 0; fila < 2; fila++) {
			for (String campo : CAMPOS_LINEA) {
				String nombre = "lineas[" + fila + "]." + campo;
				guardar.param(nombre, parametro(completa, nombre));
			}
		}
		MvcResult guardado = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/LAV-2026-*?aviso=guardada"))
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.items()).hasSize(2);
		assertThat(orden.items().get(0).descripcion()).isEqualTo("Lavado de ropa 6.2 kg");
		assertThat(orden.items().get(1).descripcion()).isEqualTo("Tenis Único x 2");
		assertThat(orden.total().centavos()).isEqualTo(32400);

		// El total guardado es el mismo que mostró la vista previa ($324.00).
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$324.00")));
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
	void elMontoDeCosturaAceptaElMismoFormatoQueElCatalogo() throws Exception {
		Servicio costura = servicio("COSTURA");

		// Misma gramática que en el catálogo (revisión L3): $ opcional y
		// comas de miles, leídos por shared.web.Captura.
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(costura.id()))
				.param("monto", "$1,050.50")
				.param("descripcion", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$1,050.50")));

		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(costura.id()))
				.param("monto", "20.00")
				.param("descripcion", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$20.00")));

		// Los textos de error siguen siendo los de esta pantalla (L3).
		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(costura.id()))
				.param("monto", "-5")
				.param("descripcion", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El monto no puede ser negativo.")));

		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(costura.id()))
				.param("monto", "abc")
				.param("descripcion", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El monto debe ser un número.")));

		mockMvc.perform(post("/ordenes/nueva/lineas")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("servicioId", String.valueOf(costura.id()))
				.param("monto", "20.005")
				.param("descripcion", "Ajuste"))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("El monto admite como máximo 2 decimales.")));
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

	// ------------------------------------------------------------- apoyo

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
