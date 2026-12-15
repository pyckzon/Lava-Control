package com.lavacontrol.order.web;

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
import com.lavacontrol.order.ModoDomicilio;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.ticket.LavaPrintProperties;
import com.lavacontrol.ticket.PdfTicketPrinter;
import com.lavacontrol.ticket.TicketCopy;
import com.lavacontrol.ticket.TicketDoc;
import com.lavacontrol.ticket.TicketDocuments;
import com.lavacontrol.ticket.TicketRenderer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * El renglón «Servicio a domicilio» con su costo en CLIENTE/CONTROL (y solo
 * el texto en CANASTA) en los tres caminos: (a) alta con domicilio → PDF,
 * (b) vista previa F10 con domicilio agregado y (c) edición en EN_PROCESO
 * agregando domicilio → reimpresión → PDF. El TOTAL cuadra líneas+domicilio.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DomicilioTicketIntegracionTest {

	private static final String CLAVE = "clave-segura-12";
	private static final Instant AHORA = Instant.parse("2026-06-15T16:00:00Z");

	@TempDir
	static Path directorio;

	@TempDir
	Path carpetaPdf;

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
	private TicketDocuments documentos;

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
		}
		if (clientes.coincidencias("5551234567").isEmpty()) {
			clienteId = clientes.crear("Cliente Domicilio Ticket", "5551234567",
					"Calle Sintetica #10", "", false, operador());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	@Test
	void altaConDomicilioElPdfClienteYControlTraenElRenglonConCosto() throws Exception {
		String folio = ordenes.crear(clienteId, lineasLavado(), null, null, 5000L,
				ModoDomicilio.COMPLETO, operador());
		TicketDoc doc = documentos.documentoPorFolio(folio);
		assertThat(doc.domicilioCentavos()).isEqualTo(8100L);
		assertThat(doc.total()).contains("$205.00");

		PdfTicketPrinter impresora = impresoraPdf();
		impresora.print(doc, TicketCopy.CLIENTE);
		impresora.print(doc, TicketCopy.CONTROL);
		impresora.print(doc, TicketCopy.CANASTA);

		assertThat(extraer("CLIENTE")).contains("Servicio a domicilio", "$81.00");
		assertThat(extraer("CONTROL")).contains("Servicio a domicilio", "$81.00");
		// CANASTA: solo el texto del servicio, sin costo ni importes.
		assertThat(extraer("CANASTA")).contains("Servicio a domicilio").doesNotContain("$81.00");
	}

	@Test
	void vistaPreviaF10ConDomicilioAgregadoTraeElRenglonConCosto() throws Exception {
		Servicio lavado = servicio("LAVADO");
		var peticion = post("/ordenes/vista-previa-ticket")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("domicilioKm", "5")
			.param("km", "5")
			.param("domicilioModo", "COMPLETO")
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg");
		String previa = mockMvc.perform(peticion)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(previa).contains("Servicio a domicilio", "$81.00", "$205.00");

		// Causa raíz corregida: km tecleados en el panel, aún sin pulsar
		// «Agregar domicilio» (domicilioKm oculto vacío), también pintan
		// el renglón con su costo en la vista previa.
		var peticionKm = post("/ordenes/vista-previa-ticket")
			.with(user("operadora.uno").roles("OPERADOR")).with(csrf())
			.param("clienteId", String.valueOf(clienteId))
			.param("km", "5")
			.param("domicilioModo", "COMPLETO")
			.param("lineas[0].servicioId", String.valueOf(lavado.id()))
			.param("lineas[0].varianteId", String.valueOf(variante(lavado, "Normal").id()))
			.param("lineas[0].cantidad", "1")
			.param("lineas[0].pesoGramos", "6.2")
			.param("lineas[0].cargas", "2")
			.param("lineas[0].montoCentavos", "0")
			.param("lineas[0].descripcion", "Lavado de ropa 6.2 kg");
		String previaKm = mockMvc.perform(peticionKm)
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		assertThat(previaKm).contains("Servicio a domicilio", "$81.00", "$205.00");
	}

	@Test
	void editarEnProcesoAgregandoDomicilioYReimprimirReflejaElRenglon() throws Exception {
		String folio = ordenes.crear(clienteId, lineasLavado(), null, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		when(reloj.ahora()).thenReturn(AHORA.plusSeconds(60));
		ordenes.editar(folio, lineasLavado(), 5000L, ModoDomicilio.COMPLETO, operador());

		TicketDoc antes = documentos.documentoPorFolio(folio);
		assertThat(antes.domicilioCentavos()).isEqualTo(8100L);

		ordenes.reimprimirTicket(folio, TicketCopy.CLIENTE, operador());
		TicketDoc doc = documentos.documentoPorFolio(folio);
		PdfTicketPrinter impresora = impresoraPdf();
		impresora.print(doc, TicketCopy.CLIENTE);
		impresora.print(doc, TicketCopy.CONTROL);
		assertThat(extraer("CLIENTE")).contains("Servicio a domicilio", "$81.00");
		assertThat(extraer("CONTROL")).contains("Servicio a domicilio", "$81.00");
		assertThat(doc.total()).contains("$205.00");
	}

	private PdfTicketPrinter impresoraPdf() {
		return new PdfTicketPrinter(
				new LavaPrintProperties("pdf", carpetaPdf.toString(), 80, 48, ""),
				new TicketRenderer(48));
	}

	private String extraer(String copia) throws Exception {
		// El nombre exacto se resuelve por glob de la copia.
		try (var stream = java.nio.file.Files.list(carpetaPdf)) {
			Path pdf = stream.filter(p -> p.getFileName().toString().contains("-" + copia + ".pdf")
					|| p.getFileName().toString().contains("-" + copia + "-R"))
				.reduce((a, b) -> b).orElseThrow();
			try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
				return new PDFTextStripper().getText(doc);
			}
		}
	}

	private List<LineaSolicitada> lineasLavado() {
		Servicio lavado = servicio("LAVADO");
		return List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
				6200, 2, "Lavado de ropa 6.2 kg"));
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
