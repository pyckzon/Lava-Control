package com.lavacontrol.order.web;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.order.EstadoOrden;
import com.lavacontrol.order.JdbcOrdenRepository;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.Orden;
import com.lavacontrol.order.OrdenItem;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.AccesoDenegadoException;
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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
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
 * Subcorte 3B + ADR-056: modificación de líneas en `RECIBIDA` y `EN_PROCESO`
 * (spec §14) y cola de autorizaciones de costura (spec §10, §13 y UX §5.6),
 * con MockMvc contra SQLite. Prueba el round-trip con los ocultos que
 * renderiza el servidor, el recálculo y el reemplazo de ítems con su
 * auditoría, el rechazo en estados no editables, el monto de variable solo
 * para el administrador (403), el conflicto optimista (409), y la cola: 403
 * para operador y soporte, firma que se conserva si el monto no cambia,
 * rechazo con motivo que deja la línea pendiente y sin doble auditoría.
 * Reloj congelado para determinismo.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class EdicionYAutorizacionesMockMvcTest {

	private static final String CLAVE = "clave-segura-12";

	private static final Instant AHORA = Instant.parse("2026-06-15T16:00:00Z");

	/** Campos ocultos que la fila renderiza y el guardado reenvía, en orden. */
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

	/** Espía para forzar el conflicto optimista del guardado de edición. */
	@MockitoSpyBean
	private JdbcOrdenRepository repositorio;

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
			clienteId = clientes.crear("Cliente de Prueba", "5551234567", "", "", false,
					operador());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	// ---------------------------------------------------------- edición

	@Test
	@Order(1)
	void editarEnRecibidaRecalculaTotalesConservaFolioYAudita() throws Exception {
		String folio = crearOrdenBasica();

		// La nota viene precargada con los ocultos del snapshot persistido.
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/editar"))
			.andExpect(content().string(containsString("Editar orden " + folio)))
			.andExpect(content().string(containsString("Guardar cambios")))
			.andReturn().getResponse().getContentAsString();
		assertThat(precargada).contains("name=\"lineas[0].servicioId\"");
		// La matriz pinta el peso en kilos, como lo captura el mostrador.
		assertThat(parametro(precargada, "lineas[0].pesoGramos")).isEqualTo("6.200");

		// Round-trip: se reenvían los campos de la fila (con el peso corregido
		// a 5 kg), como haría el navegador tras repintar la nota y guardar.
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = parametro(precargada, nombre);
			if (campo.equals("pesoGramos")) {
				valor = "5";
			}
			if (campo.equals("descripcion")) {
				valor = "Lavado de ropa 5 kg";
			}
			guardar.param(nombre, valor);
		}
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		// Folio y estado conservados; ítems reemplazados y totales recalculados.
		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.estado()).isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(editada.version()).isEqualTo(1);
		assertThat(editada.total().centavos()).isEqualTo(10000);
		assertThat(editada.items()).hasSize(1);
		assertThat(editada.items().get(0).peso().gramos()).isEqualTo(5000);
		assertThat(editada.items().get(0).subtotal().centavos()).isEqualTo(10000);
		assertThat(editada.items().get(0).descripcion()).isEqualTo("Lavado de ropa 5 kg");

		// Auditoría con los totales antes/después.
		assertThat(auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null)).isEqualTo(1);
		var eventos = auditoria.buscar("ORDEN", "ORDEN_EDITADA", null, null, null, 50, 0);
		assertThat(eventos).hasSize(1);
		assertThat(eventos.get(0).evento().antes()).contains("12400");
		assertThat(eventos.get(0).evento().despues()).contains("10000");
		assertThat(cadena.verificarCadena()).isEmpty();

		// El detalle muestra los cambios y el enlace de modificación.
		mockMvc.perform(get("/ordenes/" + folio + "?aviso=editada")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$100.00")))
			.andExpect(content().string(containsString("se actualizó correctamente")))
			.andExpect(content().string(containsString("Modificar orden")));
	}

	@Test
	@Order(2)
	void vaciarUnaFilaLaDejaFueraDelTotalYDelGuardado() throws Exception {
		String folio = crearOrdenDosLineas();

		// La nota viene precargada con las filas del snapshot persistido.
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Vista previa con la segunda fila vacía: solo cuenta la primera
		// (las filas en cero no cuentan, reporte UX §3).
		var previa = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		pegarFila(previa, precargada, 0, true);
		pegarFila(previa, precargada, 1, false);
		mockMvc.perform(previa)
			.andExpect(status().isOk())
			.andExpect(content().string(containsString("$124.00")))
			.andExpect(content().string(not(containsString("$324.00"))));

		// Guardar con esa misma nota: solo se persiste la línea con importe.
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		pegarFila(guardar, precargada, 0, true);
		pegarFila(guardar, precargada, 1, false);
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.items()).hasSize(1);
		assertThat(editada.total().centavos()).isEqualTo(12400);
	}

	@Test
	@Order(3)
	void editarEnEstadoDistintoSeRechaza() throws Exception {
		String enProceso = crearOrdenBasica();
		ordenes.cambiarEstado(enProceso, EstadoOrden.EN_PROCESO, null, operador());
		String enLista = crearOrdenBasica();
		ordenes.cambiarEstado(enLista, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(enLista, EstadoOrden.LISTA, null, operador());
		String cancelada = crearOrdenBasica();
		ordenes.cambiarEstado(cancelada, EstadoOrden.CANCELADA, "Motivo de prueba",
				administrador());

		// EN_PROCESO sí es editable (ADR-056): el GET abre la nota.
		mockMvc.perform(get("/ordenes/" + enProceso + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/editar"));

		for (String folio : new String[] { enLista, cancelada }) {
			// El GET manda al detalle con el aviso, sin formulario editable.
			mockMvc.perform(get("/ordenes/" + folio + "/editar")
					.with(user("operadora.uno").roles("OPERADOR")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=noEditable"));
			mockMvc.perform(get("/ordenes/" + folio + "?aviso=noEditable")
					.with(user("operadora.uno").roles("OPERADOR")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString(
						"Solo se pueden modificar las órdenes en estado Recibida "
								+ "o en proceso.")))
				.andExpect(content().string(not(containsString("Modificar orden"))));

			// El POST lo rechaza el dominio con 422; la fila viaja como en
			// el navegador real (ADR-055), que siempre manda las de la nota.
			mockMvc.perform(post("/ordenes/" + folio + "/editar")
					.with(user("operadora.uno").roles("OPERADOR"))
					.with(csrf())
					.param("lineas[0].servicioId", String.valueOf(servicio("LAVADO").id()))
					.param("lineas[0].varianteId",
							String.valueOf(variante(servicio("LAVADO"), "Normal").id()))
					.param("lineas[0].cantidad", "1")
					.param("lineas[0].pesoGramos", "6.2")
					.param("lineas[0].cargas", "2")
					.param("lineas[0].montoCentavos", "0")
					.param("lineas[0].descripcion", "Lavado 6.2 kg"))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(content().string(containsString("RECIBIDA o EN_PROCESO")));
		}

		// Folio inexistente:404 en GET y en POST.
		mockMvc.perform(get("/ordenes/LAV-2026-999999/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isNotFound());
		mockMvc.perform(post("/ordenes/LAV-2026-999999/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isNotFound());
	}

	@Test
	@Order(4)
	void laEdicionConservaLaCosturaAutorizadaSiElMontoNoCambia() throws Exception {
		String folio = crearOrdenConCostura();
		// Se autoriza desde la cola: la línea queda firmada.
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isFalse();

		// Editar sin tocar el monto conserva la firma (ADR-056): una edición
		// no debe reabrir una autorización ya dada, o una orden en proceso
		// quedaría bloqueada para siempre.
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			guardar.param(nombre, parametro(precargada, nombre));
		}
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(ordenes.costuraPendiente(editada)).isFalse();
		assertThat(editada.items().get(0).autorizadoPor()).isEqualTo(adminId);

		// Sin pendientes, la orden avanza a EN_PROCESO sin trabas.
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);
	}

	@Test
	@Order(41)
	void cambiarElMontoDeLaCosturaAutorizadaLaVuelveAPendiente() throws Exception {
		String folio = crearOrdenConCostura();
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isFalse();

		// El operador no puede cambiar el monto de la costura:403 de dominio
		// y la orden queda intacta.
		String comoOperadora = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		var operadorGuarda = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = campo.equals("montoCentavos") ? "120.00"
					: parametro(comoOperadora, nombre);
			operadorGuarda.param(nombre, valor);
		}
		mockMvc.perform(operadorGuarda)
			.andExpect(status().isForbidden())
			.andExpect(content().string(containsString(
					"Solo el administrador puede cambiar el monto")));
		assertThat(ordenes.porFolio(folio, operador()).total().centavos()).isEqualTo(15000);

		// El administrador cambia el monto (150.00 → 120.00): la línea vuelve
		// a la cola (ADR-056) y la orden no puede avanzar.
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = campo.equals("montoCentavos") ? "120.00"
					: parametro(precargada, nombre);
			guardar.param(nombre, valor);
		}
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(ordenes.costuraPendiente(editada)).isTrue();
		assertThat(editada.items().get(0).autorizadoPor()).isNull();
		assertThat(editada.total().centavos()).isEqualTo(12000);

		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("pendientes de autorización")));
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
	}

	@Test
	@Order(42)
	void elOperadorNoPuedeCambiarElMontoDeUnaLineaVariable() throws Exception {
		// Tintorería (sin autorización, ADR-055): el operador puede editar
		// la orden, pero cambiar el monto es del administrador (403).
		Servicio tintoreria = servicio("TINTORERIA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1, "Traje de lana",
						null, 15000)),
				null, null, operador());
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		var operadorGuarda = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = campo.equals("montoCentavos") ? "120.00"
					: parametro(precargada, nombre);
			operadorGuarda.param(nombre, valor);
		}
		mockMvc.perform(operadorGuarda)
			.andExpect(status().isForbidden())
			.andExpect(content().string(containsString(
					"Solo el administrador puede cambiar el monto")));

		// Nada cambió: ni el monto ni el total.
		Orden conservada = ordenes.porFolio(folio, operador());
		assertThat(conservada.items().get(0).precioUnitario().centavos()).isEqualTo(15000);
		assertThat(conservada.total().centavos()).isEqualTo(15000);

		// Mismo cambio con el administrador: sí pasa.
		var adminGuarda = post("/ordenes/" + folio + "/editar")
			.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = campo.equals("montoCentavos") ? "120.00"
					: parametro(precargada, nombre);
			adminGuarda.param(nombre, valor);
		}
		mockMvc.perform(adminGuarda)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));
		Orden corregida = ordenes.porFolio(folio, operador());
		assertThat(corregida.items().get(0).precioUnitario().centavos()).isEqualTo(12000);
		assertThat(corregida.total().centavos()).isEqualTo(12000);
	}

	@Test
	@Order(43)
	void editarEnProcesoAgregaServiciosYConservaFolioEstadoYAuditoria() throws Exception {
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());

		// Round-trip en patrón3A sobre la orden en proceso: la nota viene
		// precargada con las filas del snapshot y el operador agrega un
		// cobertor con el botón del catálogo (ADR-056).
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("ordenes/editar"))
			.andReturn().getResponse().getContentAsString();

		Servicio cobertor = servicio("COBERTOR");
		var agregar = post("/ordenes/vista-previa")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("folio", folio)
			.param("agregar", String.valueOf(cobertor.id()))
			.param("variante", String.valueOf(variante(cobertor, "Individual").id()));
		filaRenderizada(precargada, 0).forEach((nombre, valor) -> agregar.param(nombre, valor));
		String conNueva = mockMvc.perform(agregar)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		long editadasAntes = auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null);
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		filaRenderizada(conNueva, 0).forEach((nombre, valor) -> guardar.param(nombre, valor));
		filaRenderizada(conNueva, 1).forEach((nombre, valor) -> guardar.param(nombre, valor));
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		// Folio y estado de proceso conservados; la línea nueva persiste y
		// el total se recalcula (12400 del lavado + 8000 del cobertor).
		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.folio()).isEqualTo(folio);
		assertThat(editada.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(editada.items()).hasSize(2);
		assertThat(editada.items().get(1).servicioId()).isEqualTo(cobertor.id());
		assertThat(editada.total().centavos()).isEqualTo(12400 + 8000);
		assertThat(editada.version()).isGreaterThan(0);

		// Auditoría de la edición con el total nuevo y sin romper la cadena.
		assertThat(auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null))
			.isEqualTo(editadasAntes + 1);
		var eventos = auditoria.buscar("ORDEN", "ORDEN_EDITADA", null, null, null, 50, 0);
		assertThat(eventos.get(0).evento().despues()).contains("20400");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// --------------------------------- entrega hoy solo con express (ADR-057)

	@Test
	@Order(44)
	void editarSinExpressRechazaLaEntregaHoyYConExpressConserva() throws Exception {
		Servicio lavado = servicio("LAVADO");
		Servicio express = servicio("EXPRESS");
		LocalDate hoy = LocalDate.parse("2026-06-15");

		// Creada con entrega hoy y express: la regla del alta la dejó pasar.
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
						6200, 2, "Lavado de 6.2 kg"),
						new LineaSolicitada(express.id(), variante(express, "Normal").id(), 1,
								6200, 1, "Lavado express 6.2 kg")),
				hoy, null, operador());
		Orden creada = ordenes.porFolio(folio, operador());
		int version = creada.version();
		long total = creada.total().centavos();

		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Quitar el express de la nota:422 con el motivo junto al campo de
		// fecha (la fecha de la orden no cambia al editar, §14) y la orden
		// queda intacta: ni ítems, ni total, ni versión.
		var sinExpress = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			sinExpress.param(nombre, parametro(precargada, nombre));
		}
		String rechazada = mockMvc.perform(sinExpress)
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"La entrega hoy solo aplica si la orden incluye lavado express.")))
			.andReturn().getResponse().getContentAsString();
		assertThat(rechazada).contains("id=\"fecha-entrega-error\"");

		Orden intacta = ordenes.porFolio(folio, operador());
		assertThat(intacta.items()).hasSize(2);
		assertThat(intacta.total().centavos()).isEqualTo(total);
		assertThat(intacta.version()).isEqualTo(version);
		assertThat(intacta.fechaEntregaEstimada()).isEqualTo(hoy);

		// Con express en la nota: la edición guarda y conserva la fecha.
		var conExpress = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (int fila = 0; fila < 2; fila++) {
			for (String campo : CAMPOS_LINEA) {
				String nombre = "lineas[" + fila + "]." + campo;
				conExpress.param(nombre, parametro(precargada, nombre));
			}
		}
		mockMvc.perform(conExpress)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.fechaEntregaEstimada()).isEqualTo(hoy);
		assertThat(editada.items()).hasSize(2);
		assertThat(editada.version()).isGreaterThan(version);
	}

	@Test
	@Order(5)
	void conflictoOptimistaEnEdicionResponde409() throws Exception {
		String folio = crearOrdenBasica();
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		doReturn(0).when(repositorio)
			.actualizarTotalesConPago(anyLong(), any(Dinero.class), any(Dinero.class),
					any(Dinero.class), any(Dinero.class), any(Dinero.class), any(),
					any(Dinero.class), anyLong(), anyInt());

		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null);
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			guardar.param(nombre, parametro(precargada, nombre));
		}
		mockMvc.perform(guardar)
			.andExpect(status().isConflict())
			.andExpect(content().string(containsString("cambió mientras se actualizaba")));

		// Todo se revoca: la orden conserva sus ítems originales y no audita.
		Orden conservada = ordenes.porFolio(folio, operador());
		assertThat(conservada.total().centavos()).isEqualTo(12400);
		assertThat(conservada.items().get(0).peso().gramos()).isEqualTo(6200);
		assertThat(auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null))
			.isEqualTo(eventosAntes);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(6)
	void editarRechazaClienteInactivo() throws Exception {
		String folio = crearOrdenBasica();
		long bajaId = clientes.crear("Cliente Baja Edición", "5559876543", "", "", false,
				operador());
		clientes.desactivar(bajaId, administrador());
		// Se reasigna la orden al cliente inactivo por SQL: es el estado que
		// el dominio debe rechazar (el cliente no se puede cambiar en la
		// edición, pero el histórico puede quedar con una baja posterior).
		jdbc.sql("UPDATE orden SET cliente_id = :cliente WHERE folio = :folio")
			.param("cliente", bajaId)
			.param("folio", folio)
			.update();

		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			guardar.param(nombre, parametro(precargada, nombre));
		}
		mockMvc.perform(guardar)
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("cliente está desactivado")));
	}

	// ------------------------------------------------------ autorizaciones

	@Test
	@Order(7)
	void operadorYSoporteNoEntranALaCola() throws Exception {
		String folio = crearOrdenConCostura();

		mockMvc.perform(get("/autorizaciones")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());
		mockMvc.perform(get("/autorizaciones")
				.with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/rechazar")
				.with(user("soporte.uno").roles("SOPORTE"))
				.with(csrf())
				.param("motivo", "Motivo"))
			.andExpect(status().isForbidden());

		// Y el servicio vuelve a comprobarlo (defensa en profundidad).
		assertThatThrownBy(() -> ordenes.pendientesDeAutorizacion(operador()))
			.isInstanceOf(AccesoDenegadoException.class);
		assertThatThrownBy(() -> ordenes.autorizarCostura(folio, 1, operador()))
			.isInstanceOf(AccesoDenegadoException.class);
	}

	@Test
	@Order(8)
	void laColaListaSoloPendientesReales() throws Exception {
		String pendiente = crearOrdenConCostura();
		String sinCostura = crearOrdenBasica();
		String yaAutorizada = crearOrdenConCostura();
		mockMvc.perform(post("/autorizaciones/" + yaAutorizada + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());

		mockMvc.perform(get("/autorizaciones").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(view().name("autorizaciones"))
			.andExpect(content().string(containsString(pendiente)))
			.andExpect(content().string(containsString("Cliente de Prueba")))
			.andExpect(content().string(containsString("Ajuste de falda")))
			.andExpect(content().string(containsString("$150.00")))
			.andExpect(content().string(not(containsString(sinCostura))))
			.andExpect(content().string(not(containsString(yaAutorizada))));
	}

	@Test
	@Order(9)
	void autorizarFirmaYAuditaSinCambiarMontoYDesbloqueaElAvance() throws Exception {
		String folio = crearOrdenConCostura();

		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(containsString("costura pendiente de autorización")));

		long eventosAntes = auditoria.contar("ORDEN", "COSTURA_AUTORIZADA", null, null, null);
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/autorizaciones?aviso=autorizada"));

		// Firmada por el administrador, con el mismo monto.
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(ordenes.costuraPendiente(orden)).isFalse();
		OrdenItem linea = orden.items().get(0);
		assertThat(linea.autorizadoPor()).isEqualTo(adminId);
		assertThat(linea.precioUnitario().centavos()).isEqualTo(15000);

		assertThat(auditoria.contar("ORDEN", "COSTURA_AUTORIZADA", null, null, null))
			.isEqualTo(eventosAntes + 1);
		var evento = auditoria.buscar("ORDEN", "COSTURA_AUTORIZADA", null, null, null, 50, 0)
			.get(0);
		assertThat(evento.evento().antes()).contains("15000");
		assertThat(evento.evento().despues()).contains("15000");
		assertThat(evento.evento().actorId()).isEqualTo(adminId);
		assertThat(cadena.verificarCadena()).isEmpty();

		// El detalle ya no avisa y EN_PROCESO deja de estar bloqueada.
		mockMvc.perform(get("/ordenes/" + folio).with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(content().string(not(containsString("costura pendiente de autorización"))));
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);
	}

	@Test
	@Order(10)
	void rechazarExigeMotivoYLaLineaSiguePendiente() throws Exception {
		String folio = crearOrdenConCostura();
		long eventosAntes = auditoria.contar("ORDEN", "COSTURA_RECHAZADA", null, null, null);

		// Sin motivo no se rechaza y no queda registro.
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/rechazar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("requiere un motivo")));
		assertThat(auditoria.contar("ORDEN", "COSTURA_RECHAZADA", null, null, null))
			.isEqualTo(eventosAntes);
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isTrue();

		// Con motivo: queda registrado con el texto y la línea sigue pendiente.
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/rechazar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("motivo", "El monto está mal capturado"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/autorizaciones?aviso=rechazada"));

		assertThat(auditoria.contar("ORDEN", "COSTURA_RECHAZADA", null, null, null))
			.isEqualTo(eventosAntes + 1);
		var evento = auditoria.buscar("ORDEN", "COSTURA_RECHAZADA", null, null, null, 50, 0)
			.get(0);
		assertThat(evento.evento().despues()).contains("El monto está mal capturado");
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isTrue();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(11)
	void autorizarDosVecesNoDuplicaAuditoria() throws Exception {
		String folio = crearOrdenConCostura();
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		long eventos = auditoria.contar("ORDEN", "COSTURA_AUTORIZADA", null, null, null);

		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString("ya no está pendiente")));

		assertThat(auditoria.contar("ORDEN", "COSTURA_AUTORIZADA", null, null, null))
			.isEqualTo(eventos);
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).autorizadoPor())
			.isEqualTo(adminId);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(12)
	void laColaRechazaItemInexistenteYOrdenNoRecibida() throws Exception {
		long autorizadasAntes = auditoria.contar("ORDEN", "COSTURA_AUTORIZADA", null, null, null);

		// Línea u orden inexistente:404 claro, en autorizar y en rechazar.
		mockMvc.perform(post("/autorizaciones/LAV-2026-999999/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isNotFound());
		mockMvc.perform(post("/autorizaciones/LAV-2026-999999/1/rechazar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("motivo", "Motivo"))
			.andExpect(status().isNotFound());

		// La cola solo opera mientras la orden es editable (RECIBIDA o
		// EN_PROCESO): autorizar y rechazar sobre una cancelada se rechaza.
		String folio = crearOrdenConCostura();
		ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "Motivo de prueba",
				administrador());
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"solo opera sobre órdenes en RECIBIDA o EN_PROCESO")));
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/rechazar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("motivo", "Motivo"))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"solo opera sobre órdenes en RECIBIDA o EN_PROCESO")));
		assertThat(auditoria.contar("ORDEN", "COSTURA_AUTORIZADA", null, null, null))
			.isEqualTo(autorizadasAntes);
	}

	@Test
	@Order(13)
	void losPostDeEdicionYColaExigenCsrf() throws Exception {
		String folio = crearOrdenBasica();
		mockMvc.perform(post("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isForbidden());

		String costura = crearOrdenConCostura();
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/rechazar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.param("motivo", "Motivo"))
			.andExpect(status().isForbidden());

		mockMvc.perform(post("/ordenes/vista-previa")
				.with(user("operadora.uno").roles("OPERADOR"))
				.param("lineas[0].servicioId", String.valueOf(servicio("LAVADO").id()))
				.param("lineas[0].pesoGramos", "6.2"))
			.andExpect(status().isForbidden());
	}

	// ------------------------------------- decisiones de la revisión 3B

	@Test
	@Order(14)
	void laColaNoMuestraCosturasDeOrdenesCanceladas() throws Exception {
		String cancelada = crearOrdenConCostura();
		ordenes.cambiarEstado(cancelada, EstadoOrden.CANCELADA, "Motivo de prueba",
				administrador());

		mockMvc.perform(get("/autorizaciones").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(not(containsString(cancelada))));
	}

	@Test
	@Order(15)
	void laEdicionPrecargaElMontoDeLaCosturaAunqueTengaVariante() throws Exception {
		// El catálogo admite una variante en Costura: el monto precargado
		// debe salir del tipo PRECIO_VARIABLE, no de que la variante falte.
		Servicio costura = servicio("COSTURA");
		long varianteId = jdbc.sql("""
				INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos,
				                               es_grande, es_extra_grande, activo, unidades_tramo)
				VALUES (:servicioId, 'Trabajo especial', 0, 0, 0, 1, 1)
				RETURNING id
				""")
			.param("servicioId", costura.id())
			.query(Long.class)
			.single();
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), varianteId, 1, 0, 1,
						"Ajuste con variante", null, 15000)),
				null, null, operador());

		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(parametro(precargada, "lineas[0].varianteId"))
			.isEqualTo(String.valueOf(varianteId));
		// El monto precargado se pinta en pesos, como lo captura el mostrador.
		assertThat(parametro(precargada, "lineas[0].montoCentavos")).isEqualTo("150.00");

		// Round-trip: el monto capturado sobrevive al guardado.
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			guardar.param(nombre, parametro(precargada, nombre));
		}
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.items().get(0).varianteId()).isEqualTo(varianteId);
		assertThat(editada.items().get(0).precioUnitario().centavos()).isEqualTo(15000);
		assertThat(editada.total().centavos()).isEqualTo(15000);
	}

	@Test
	@Order(16)
	void editarCompensandoTotalesDejaLasLineasEnElEvento() throws Exception {
		String folio = crearOrdenDosLineas();

		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		// Baja una línea (6.2 → 5.0 kg) y sube la otra (2 → 3 tenis).
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = parametro(precargada, nombre);
			if (campo.equals("pesoGramos")) {
				valor = "5";
			}
			if (campo.equals("descripcion")) {
				valor = "Lavado de ropa 5 kg";
			}
			guardar.param(nombre, valor);
		}
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[1]." + campo;
			String valor = parametro(precargada, nombre);
			if (campo.equals("cantidad")) {
				valor = "3";
			}
			if (campo.equals("descripcion")) {
				valor = "Tenis Único x 3";
			}
			guardar.param(nombre, valor);
		}
		long editadasAntes = auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null);
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		// 5 kg → $100.00 y 3 tenis → $300.00.
		assertThat(ordenes.porFolio(folio, operador()).total().centavos()).isEqualTo(40000);
		assertThat(auditoria.contar("ORDEN", "ORDEN_EDITADA", null, null, null))
			.isEqualTo(editadasAntes + 1);

		// El evento lleva totales y un resumen por línea, con las líneas
		// distintas antes y después (spec §13).
		var evento = auditoria.buscar("ORDEN", "ORDEN_EDITADA", null, null, null, 50, 0).get(0);
		String antes = evento.evento().antes();
		String despues = evento.evento().despues();
		assertThat(antes).contains("12400").contains("20000");
		assertThat(despues).contains("10000").contains("30000");
		assertThat(despues)
			.contains("\"linea\":1")
			.contains("\"servicio_id\":")
			.contains("\"variante_id\":")
			.contains("\"cantidad\":3")
			.contains("\"peso_gramos\":5000")
			.contains("\"monto_centavos\":")
			.contains("\"subtotal_centavos\":")
			.contains("\"autorizado_por\":");
		assertThat(despues).isNotEqualTo(antes);
	}

	@Test
	@Order(17)
	void guardarConLaMatrizVaciaResponde422SinCrearOrden() throws Exception {
		long ordenesAntes = contarOrdenes();

		// Ninguna fila con importe: el guardado se bloquea con un mensaje
		// claro, sin consumir folio (reporte UX §4).
		MvcResult resultado = mockMvc.perform(post("/ordenes/nueva")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("clienteId", String.valueOf(clienteId)))
			.andExpect(status().isUnprocessableEntity())
			.andExpect(view().name("ordenes/nueva"))
			.andExpect(content().string(containsString(
					"Agregue al menos un servicio con los botones de arriba.")))
			.andReturn();

		// Nada se creó y la nota se repinta completa con el cliente elegido y
		// el estado vacío de la nota por botones (ADR-055).
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
		String repintada = resultado.getResponse().getContentAsString();
		assertThat(parametro(repintada, "clienteId")).isEqualTo(String.valueOf(clienteId));
		assertThat(repintada).contains("Elija un servicio con los botones de arriba");
	}

	@Test
	@Order(18)
	void elTotalMostradoEsIgualAlTotalGuardado() throws Exception {
		Servicio lavado = servicio("LAVADO");
		String previa = mockMvc.perform(post("/ordenes/vista-previa")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6.2")
				.param("lineas[0].cargas", "2")
				.param("lineas[0].montoCentavos", "0")
				.param("lineas[0].descripcion", ""))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		String totalPrevio = totalEn(previa);
		assertThat(totalPrevio).isEqualTo("$124.00");

		var guardar = post("/ordenes/nueva")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("clienteId", String.valueOf(clienteId));
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			guardar.param(nombre, parametro(previa, nombre));
		}
		MvcResult guardado = mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andReturn();
		String folio = folioDe(guardado.getResponse().getRedirectedUrl());

		String detalle = mockMvc.perform(get("/ordenes/" + folio)
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(totalEn(detalle)).isEqualTo(totalPrevio);
		assertThat(ordenes.porFolio(folio, operador()).total().centavos()).isEqualTo(12400);
	}

	@Test
	@Order(19)
	void laEdicionConservaLaFirmaDeLasLineasQueNoCambianYSuscribeLasNuevas() throws Exception {
		// Creada por el operador: su línea queda firmada por ella.
		String folio = crearOrdenBasica();
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).autorizadoPor())
			.isEqualTo(operadorId);

		// El administrador agrega una línea de tenis desde la edición con el
		// botón del catálogo (ADR-055): la nota resultante trae las dos
		// filas y de ahí se guarda el round-trip.
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		Servicio tenis = servicio("TENIS");
		// La nota de edición precarga las filas persistidas y trae los
		// mismos botones que la captura (ADR-055).
		assertThat(filaRenderizada(precargada, 0)).containsKey("lineas[0].servicioId");
		assertThat(precargada).contains(">Lavado</button>", ">Costura</button>",
				">+ Servicio a Domicilio</button>");

		var agregar = post("/ordenes/vista-previa")
			.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("folio", folio)
			.param("agregar", String.valueOf(tenis.id()))
			.param("variante", String.valueOf(variante(tenis, "Único").id()));
		filaRenderizada(precargada, 0).forEach((nombre, valor) -> agregar.param(nombre, valor));
		String conNueva = mockMvc.perform(agregar)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf());
		filaRenderizada(conNueva, 0).forEach((nombre, valor) -> guardar.param(nombre, valor));
		Map<String, String> filaNueva = filaRenderizada(conNueva, 1);
		filaNueva.put("lineas[1].cantidad", "2");
		filaNueva.forEach((nombre, valor) -> guardar.param(nombre, valor));
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.items()).hasSize(2);
		// La línea que coincide en posición, servicio y variante conserva la
		// firma original...
		OrdenItem conservada = editada.items().get(0);
		assertThat(conservada.linea()).isEqualTo(1);
		assertThat(conservada.servicioId()).isEqualTo(servicio("LAVADO").id());
		assertThat(conservada.autorizadoPor()).isEqualTo(operadorId);
		// ...y la línea nueva se firma con quien editó.
		OrdenItem nueva = editada.items().get(1);
		assertThat(nueva.linea()).isEqualTo(2);
		assertThat(nueva.servicioId()).isEqualTo(tenis.id());
		assertThat(nueva.autorizadoPor()).isEqualTo(adminId);
	}

	@Test
	@Order(20)
	void editarConVarianteDesactivadaSeRechaza() throws Exception {
		// Caracterización de ADR-052: la edición re-resuelve desde el catálogo
		// actual; con la variante desactivada no se puede editar hasta
		// reactivarla.
		Servicio edredon = servicio("EDREDON");
		VarianteServicio kingsize = variante(edredon, "Kingsize");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(edredon.id(), kingsize.id(), 1, 0, 1,
						"Edredón kingsize")),
				null, null, operador());

		catalogo.desactivarVariante(kingsize.id(), administrador());
		try {
			String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
					.with(user("operadora.uno").roles("OPERADOR")))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
			var guardar = post("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf());
			for (String campo : CAMPOS_LINEA) {
				String nombre = "lineas[0]." + campo;
				guardar.param(nombre, parametro(precargada, nombre));
			}
			mockMvc.perform(guardar)
				.andExpect(status().isUnprocessableEntity())
				.andExpect(content().string(containsString("está desactivada")));
		}
		finally {
			catalogo.activarVariante(kingsize.id(), administrador());
		}
	}

	@Test
	@Order(21)
	void laEdicionAplicaElMinimoYElMedioCentavoComoElGuardado() throws Exception {
		// El GET de edición muestra el total persistido.
		String folio = crearOrdenBasica();
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(totalEn(precargada)).isEqualTo("$124.00");

		// Bajo el mínimo: 4.999 kg → peso facturable 5000 g → $100.00.
		guardarLineaEditada(folio, precargada, "4.999", "Lavado de ropa 4.999 kg");
		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.items().get(0).peso().gramos()).isEqualTo(4999);
		assertThat(editada.items().get(0).pesoFacturable().gramos()).isEqualTo(5000);
		assertThat(editada.total().centavos()).isEqualTo(10000);

		// Medio centavo: 6.201 kg → $124.02.
		String otro = crearOrdenBasica();
		String otroPrecargada = mockMvc.perform(get("/ordenes/" + otro + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		guardarLineaEditada(otro, otroPrecargada, "6.201", "Lavado de ropa 6.201 kg");
		assertThat(ordenes.porFolio(otro, operador()).total().centavos()).isEqualTo(12402);
	}

	@Test
	@Order(22)
	void losCamposCsrfRenderizadosSirvenParaEditarYAutorizar() throws Exception {
		// Editar: el token que sirve el formulario, sin el atajo de la prueba.
		String folio = crearOrdenBasica();
		MvcResult getEditar = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andReturn();
		String htmlEditar = getEditar.getResponse().getContentAsString();
		String token = parametro(htmlEditar, "_csrf");
		MockHttpSession sesion = (MockHttpSession) getEditar.getRequest().getSession(false);
		assertThat(sesion).isNotNull();

		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.session(sesion)
			.param("_csrf", token);
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			guardar.param(nombre, parametro(htmlEditar, nombre));
		}
		mockMvc.perform(guardar).andExpect(status().is3xxRedirection());

		// Autorizar: mismo mecanismo con el token de la cola.
		String costura = crearOrdenConCostura();
		MvcResult getCola = mockMvc.perform(get("/autorizaciones")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andReturn();
		String tokenCola = parametro(getCola.getResponse().getContentAsString(), "_csrf");
		MockHttpSession sesionCola = (MockHttpSession) getCola.getRequest().getSession(false);
		assertThat(sesionCola).isNotNull();

		mockMvc.perform(post("/autorizaciones/" + costura + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.session(sesionCola)
				.param("_csrf", tokenCola))
			.andExpect(status().is3xxRedirection());
	}

	@Test
	@Order(23)
	void laEdicionRechazaLineasVaciasYAlSoporte() throws Exception {
		// Cero líneas con importe: 422 y la orden conserva lo que tenía.
		String folio = crearOrdenBasica();
		Orden antes = ordenes.porFolio(folio, operador());
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		pegarFila(guardar, precargada, 0, false);
		mockMvc.perform(guardar)
			.andExpect(status().isUnprocessableEntity())
			.andExpect(content().string(containsString(
					"Agregue al menos un servicio con los botones de arriba.")));
		Orden despues = ordenes.porFolio(folio, operador());
		assertThat(despues.items()).hasSize(antes.items().size());
		assertThat(despues.total()).isEqualTo(antes.total());

		// Soporte no entra a la edición, ni en GET ni en POST.
		mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("soporte.uno").roles("SOPORTE")))
			.andExpect(status().isForbidden());
		mockMvc.perform(post("/ordenes/" + folio + "/editar")
				.with(user("soporte.uno").roles("SOPORTE"))
				.with(csrf()))
			.andExpect(status().isForbidden());
	}

	// ------------------------- regresiones HIGH-1 y HIGH-2 de la revisión

	@Test
	@Order(45)
	void laColaOperaSobreOrdenesEnProcesoConCosturaPendiente() throws Exception {
		// Una orden en EN_PROCESO cuya costura vuelve a quedar pendiente por
		// una edición del administrador debe verse y resolverse en la cola
		// (HIGH-1); solo CANCELADA/LISTA quedan fuera.
		String folio = crearOrdenConCostura();
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		mockMvc.perform(post("/ordenes/" + folio + "/procesar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);

		Servicio costura = servicio("COSTURA");
		ordenes.editar(folio,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1,
						"Ajuste de falda", null, 12000)),
				administrador());
		Orden enProceso = ordenes.porFolio(folio, operador());
		assertThat(enProceso.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(ordenes.costuraPendiente(enProceso)).isTrue();

		mockMvc.perform(get("/autorizaciones").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(folio)))
			.andExpect(content().string(containsString("$120.00")));

		mockMvc.perform(post("/autorizaciones/" + folio + "/1/rechazar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf())
				.param("motivo", "Monto por revisar"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/autorizaciones?aviso=rechazada"));
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isTrue();

		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		Orden finalOrden = ordenes.porFolio(folio, operador());
		assertThat(ordenes.costuraPendiente(finalOrden)).isFalse();
		assertThat(finalOrden.items().get(0).autorizadoPor()).isEqualTo(adminId);
		assertThat(finalOrden.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
	}

	@Test
	@Order(46)
	void renombrarLaDescripcionNoEvadeElControlDelMontoVariable() throws Exception {
		// HIGH-2: cambiar la descripción a la vez que el monto ya no escapa
		// al control; el emparejamiento es por posición, servicio y variante.
		Servicio tintoreria = servicio("TINTORERIA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1,
						"Traje de lana", null, 15000)),
				null, null, operador());
		String precargada = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();

		var operadorGuarda = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = parametro(precargada, nombre);
			if (campo.equals("montoCentavos")) {
				valor = "120.00";
			}
			if (campo.equals("descripcion")) {
				valor = "Traje de lana (renombrado)";
			}
			operadorGuarda.param(nombre, valor);
		}
		mockMvc.perform(operadorGuarda)
			.andExpect(status().isForbidden())
			.andExpect(content().string(containsString(
					"Solo el administrador puede cambiar el monto")));

		Orden intacta = ordenes.porFolio(folio, operador());
		assertThat(intacta.items().get(0).descripcion()).isEqualTo("Traje de lana");
		assertThat(intacta.items().get(0).precioUnitario().centavos()).isEqualTo(15000);
		assertThat(intacta.total().centavos()).isEqualTo(15000);
	}

	@Test
	@Order(47)
	void enProcesoElOperadorNoAgregaUnaLineaVariableNueva() throws Exception {
		// HIGH-2: una línea variable nueva en EN_PROCESO fija un monto que
		// el operador no puede decidir; en RECIBIDA sí puede (queda pendiente
		// de autorización), pero aquí exige administrador.
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		Servicio lavado = servicio("LAVADO");
		Servicio costura = servicio("COSTURA");

		var operadorGuarda = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf())
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg")
			.param("lineas[1].servicioId", String.valueOf(costura.id()))
			.param("lineas[1].varianteId", "")
			.param("lineas[1].cantidad", "1")
			.param("lineas[1].pesoGramos", "0")
			.param("lineas[1].cargas", "1")
			.param("lineas[1].montoCentavos", "150.00")
			.param("lineas[1].descripcion", "Ajuste nuevo");
		mockMvc.perform(operadorGuarda)
			.andExpect(status().isForbidden())
			.andExpect(content().string(containsString(
					"Solo el administrador puede cambiar el monto")));

		Orden intacta = ordenes.porFolio(folio, operador());
		assertThat(intacta.items()).hasSize(1);
		assertThat(intacta.total().centavos()).isEqualTo(12400);

		// El administrador sí agrega la línea; queda pendiente en la cola.
		var adminGuarda = post("/ordenes/" + folio + "/editar")
			.with(user("duenio").roles("ADMINISTRADOR"))
			.with(csrf())
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg")
			.param("lineas[1].servicioId", String.valueOf(costura.id()))
			.param("lineas[1].varianteId", "")
			.param("lineas[1].cantidad", "1")
			.param("lineas[1].pesoGramos", "0")
			.param("lineas[1].cargas", "1")
			.param("lineas[1].montoCentavos", "150.00")
			.param("lineas[1].descripcion", "Ajuste nuevo");
		mockMvc.perform(adminGuarda)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden conCostura = ordenes.porFolio(folio, operador());
		assertThat(conCostura.items()).hasSize(2);
		assertThat(conCostura.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(ordenes.costuraPendiente(conCostura)).isTrue();
	}

	@Test
	@Order(48)
	void enRecibidaDesplazarUnaLineaVariableLaDejaPendienteDeAutorizacion() throws Exception {
		// HIGH-2, caso límite: si el operador mueve posiciones en RECIBIDA
		// para cambiar el monto de una costura ya autorizada, la línea nueva
		// no coincide con su posición previa y queda pendiente (sin firma):
		// la cola la muestra con el monto nuevo y solo el administrador puede
		// autorizarla antes de avanzar la orden (ADR-051, §10).
		String folio = crearOrdenConCostura();
		mockMvc.perform(post("/autorizaciones/" + folio + "/1/autorizar")
				.with(user("duenio").roles("ADMINISTRADOR"))
				.with(csrf()))
			.andExpect(status().is3xxRedirection());
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isFalse();

		Servicio lavado = servicio("LAVADO");
		Servicio costura = servicio("COSTURA");
		mockMvc.perform(post("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR"))
				.with(csrf())
				.param("lineas[0].servicioId", String.valueOf(lavado.id()))
				.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
				.param("lineas[0].cantidad", "1")
				.param("lineas[0].pesoGramos", "6.2")
				.param("lineas[0].cargas", "2")
				.param("lineas[0].montoCentavos", "0")
				.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg")
				.param("lineas[1].servicioId", String.valueOf(costura.id()))
				.param("lineas[1].varianteId", "")
				.param("lineas[1].cantidad", "1")
				.param("lineas[1].pesoGramos", "0")
				.param("lineas[1].cargas", "1")
				.param("lineas[1].montoCentavos", "200.00")
				.param("lineas[1].descripcion", "Ajuste de falda"))
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));

		Orden editada = ordenes.porFolio(folio, operador());
		assertThat(editada.items()).hasSize(2);
		OrdenItem costuraEditada = editada.items().get(1);
		assertThat(costuraEditada.linea()).isEqualTo(2);
		assertThat(costuraEditada.precioUnitario().centavos()).isEqualTo(20000);
		assertThat(costuraEditada.autorizadoPor()).isNull();
		assertThat(ordenes.costuraPendiente(editada)).isTrue();

		mockMvc.perform(get("/autorizaciones").with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andExpect(content().string(containsString(folio)))
			.andExpect(content().string(containsString("$200.00")));
	}

	@Test
	@Order(49)
	void pulidoVisualEditarYAutorizacionesTienenUnSoloPrimario() throws Exception {
		// M3: en edición el único primario es «Guardar cambios», y la
		// región de anuncio vive fuera de #nota como en la captura (H1).
		String folio = crearOrdenBasica();
		String editar = mockMvc.perform(get("/ordenes/" + folio + "/editar")
				.with(user("operadora.uno").roles("OPERADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(editar.split("class=\"primario\"", -1).length - 1).isEqualTo(1);
		assertThat(editar.split("aria-current=\"page\"", -1).length - 1).isEqualTo(1);
		assertThat(editar.split("id=\"anuncio-nota\"", -1).length - 1).isEqualTo(1);
		assertThat(editar.indexOf("id=\"anuncio-nota\""))
			.isLessThan(editar.indexOf("id=\"nota\""));
		// Contexto de edición (Tanda B) y diálogo de vista previa F10.
		assertThat(editar).contains("Editando a:", "Cliente de Prueba", folio,
				"<dialog id=\"vista-previa-ticket\"", "id=\"boton-vista-previa\"",
				"Vista previa (F10)");

		// Autorizaciones: «Autorizar» por fila es secundario; sin primario
		// duplicado cuando hay costura pendiente.
		crearOrdenConCostura();
		String cola = mockMvc.perform(get("/autorizaciones")
				.with(user("duenio").roles("ADMINISTRADOR")))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		// Todas sus acciones son por fila: ningún primario en la pantalla.
		assertThat(cola.split("class=\"primario\"", -1).length - 1).isEqualTo(0);
		assertThat(cola).contains("class=\"secundario\">Autorizar</button>");
	}

	// ------------------------------------------------------------- apoyo

	private String crearOrdenBasica() {
		Servicio lavado = servicio("LAVADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
						2, "Lavado de ropa 6.2 kg")),
				null, null, operador());
	}

	private String crearOrdenDosLineas() {
		Servicio lavado = servicio("LAVADO");
		Servicio tenis = servicio("TENIS");
		return ordenes.crear(clienteId,
				List.of(
						new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
								2, "Lavado de ropa 6.2 kg"),
						new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 2, 0, 1,
								"Tenis Único x 2")),
				null, null, operador());
	}

	private String crearOrdenConCostura() {
		Servicio costura = servicio("COSTURA");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Ajuste de falda", null,
						15000)),
				null, null, operador());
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

	/**
	 * Pega en la petición los campos de una fila tal como los renderizó el
	 * servidor. Con {@code llena=false} deja vacías las capturas —como si el
	 * mostrador las hubiera borrado— pero conserva los identificadores, que
	 * siempre viajan en la fila.
	 */
	private static void pegarFila(MockHttpServletRequestBuilder peticion, String html, int fila,
			boolean llena) {
		Map<String, String> campos = filaRenderizada(html, fila);
		if (!llena) {
			campos.replaceAll((nombre, valor) -> nombre.endsWith("servicioId")
					|| nombre.endsWith("varianteId") ? valor : "");
		}
		campos.forEach((nombre, valor) -> peticion.param(nombre, valor));
	}

	/** Los campos de una fila renderizada, listos para reenviar o corregir. */
	private static Map<String, String> filaRenderizada(String html, int fila) {
		Map<String, String> campos = new LinkedHashMap<>();
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[" + fila + "]." + campo;
			campos.put(nombre, parametro(html, nombre));
		}
		return campos;
	}

	/** Lee un campo renderizado en una respuesta HTML (patrón del 3A). */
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

	/** Guarda la edición reenviando los ocultos, con el peso ya corregido. */
	private void guardarLineaEditada(String folio, String precargada, String peso,
			String descripcion) throws Exception {
		var guardar = post("/ordenes/" + folio + "/editar")
			.with(user("operadora.uno").roles("OPERADOR"))
			.with(csrf());
		for (String campo : CAMPOS_LINEA) {
			String nombre = "lineas[0]." + campo;
			String valor = parametro(precargada, nombre);
			if (campo.equals("pesoGramos")) {
				valor = peso;
			}
			if (campo.equals("descripcion")) {
				valor = descripcion;
			}
			guardar.param(nombre, valor);
		}
		mockMvc.perform(guardar)
			.andExpect(status().is3xxRedirection())
			.andExpect(redirectedUrlPattern("/ordenes/" + folio + "?aviso=editada"));
	}

	/** El total que muestra un fragmento o una página, tal cual. */
	private static String totalEn(String html) {
		Matcher coincidencia = Pattern
			.compile("<strong>Total</strong>\\s*<span>([^<]+)</span>")
			.matcher(html);
		assertThat(coincidencia.find()).as("la página muestra el total").isTrue();
		return coincidencia.group(1);
	}

	private long contarOrdenes() {
		return jdbc.sql("SELECT COUNT(*) FROM orden").query(Long.class).single();
	}

	private static String folioDe(String url) {
		return url.substring("/ordenes/".length(), url.indexOf('?'));
	}

	private Usuario operador() {
		return usuarios.porId(operadorId).orElseThrow();
	}

	private Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

}
