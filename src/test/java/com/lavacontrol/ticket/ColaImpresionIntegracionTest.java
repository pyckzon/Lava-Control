package com.lavacontrol.ticket;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.catalogo.CatalogoRepository;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioRepository;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.web.Formato;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Cola de tickets contra SQLite en archivo (spec §11.4, §16.4 y §16.5) con
 * el adaptador falso: las tres copias originales de una orden normal salen
 * IMPRESO, reprocesar no duplica, la costura no encola hasta autorizar, un
 * fallo de impresión queda FALLIDO sin tocar el original, los huérfanos
 * viejos se recuperan y la reimpresión crea trabajos nuevos con
 * {@code reimpresion_de} auditado. El reloj está congelado: los 2 minutos de
 * huérfano se calculan contra él.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ColaImpresionIntegracionTest {

	private static final String CLAVE = "clave-segura-12";

	/** 10:00 en America/Mexico_City: fecha y hora del ticket. */
	private static final Instant AHORA = Instant.parse("2026-06-15T16:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@MockitoBean
	private Reloj reloj;

	/** Espía para forzar fallos de reclamo y de marcado (M-1 y M-2). */
	@MockitoSpyBean
	private JdbcTrabajoImpresionRepository repositorio;

	@Autowired
	private OrdenService ordenes;

	@Autowired
	private ColaImpresion cola;

	@Autowired
	private FakeTicketPrinter impresora;

	@Autowired
	private CatalogoRepository catalogo;

	@Autowired
	private ClienteService clientes;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private UsuarioService usuariosServicio;

	@Autowired
	private NegocioRepository negocio;

	@Autowired
	private AuditoriaRepository auditoria;

	@Autowired
	private AuditoriaService cadena;

	@Autowired
	private JdbcClient jdbc;

	private long adminId;
	private long operadorId;
	private long clienteId;

	@BeforeEach
	void preparar() {
		when(reloj.ahora()).thenReturn(AHORA);
		impresora.limpiar();
		if (usuarios.contarTodos() == 0) {
			adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			operadorId = usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana",
					Rol.OPERADOR, adminId);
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

	// ------------------------------------------------------------ originales

	@Test
	@Order(1)
	void unaOrdenNormalImprimeLasTresCopiasOriginales() {
		long impresosAntes = contar("TICKET_IMPRESO");

		String folio = crearOrdenBasica();

		List<TrabajoImpresion> trabajos = trabajosDe(folio);
		assertThat(trabajos).hasSize(3);
		assertThat(trabajos).allSatisfy(trabajo -> {
			assertThat(trabajo.esOriginal()).isTrue();
			assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO);
			assertThat(trabajo.intentos()).isEqualTo(1);
			assertThat(trabajo.reimpresionDe()).isNull();
			assertThat(trabajo.impresoAt()).isEqualTo(AHORA);
		});
		assertThat(trabajos).extracting(TrabajoImpresion::copia)
			.containsExactlyInAnyOrder(TicketCopy.CLIENTE, TicketCopy.CONTROL,
					TicketCopy.CANASTA);

		// El adaptador falso recibió exactamente tres documentos (§16.4).
		assertThat(impresora.capturas()).hasSize(3);
		assertThat(impresora.capturas())
			.allSatisfy(captura -> assertThat(captura.texto()).contains(folio));
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes + 3);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(2)
	void volverAProcesarNoDuplicaLosOriginales() {
		String folio = crearOrdenBasica();
		impresora.limpiar();
		long impresosAntes = contar("TICKET_IMPRESO");

		cola.procesarPendientes();

		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(trabajo -> {
			assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO);
			assertThat(trabajo.intentos()).isEqualTo(1);
		});
		assertThat(impresora.capturas()).isEmpty();
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes);
	}

	// -------------------------------------------------------------- costura

	@Test
	@Order(3)
	void unaOrdenConCosturaNoEncolaHastaAutorizarLaUltimaLinea() {
		Servicio lavado = servicio("LAVADO");
		Servicio costura = servicio("COSTURA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
						2, "Lavado 6.2 kg"),
						new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de falda", null,
								15000)),
				null, null, operador());

		// Sin tickets mientras la costura pueda cambiar el precio (§11.4).
		assertThat(trabajosDe(folio)).isEmpty();
		cola.procesarPendientes();
		assertThat(impresora.capturas()).isEmpty();

		long impresosAntes = contar("TICKET_IMPRESO");
		ordenes.autorizarCostura(folio, 2, administrador());

		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(
				trabajo -> assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO));
		assertThat(impresora.capturas()).hasSize(3);
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes + 3);
	}

	// --------------------------------------------------------------- fallos

	@Test
	@Order(4)
	void elFalloDeImpresionQuedaFallidoSinDuplicarElOriginal() {
		long fallidosAntes = contar("TICKET_FALLIDO");
		impresora.fallarTodo();

		String folio = crearOrdenBasica();

		List<TrabajoImpresion> trabajos = trabajosDe(folio);
		assertThat(trabajos).hasSize(3);
		assertThat(trabajos).allSatisfy(trabajo -> {
			assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.FALLIDO);
			assertThat(trabajo.intentos()).isEqualTo(1);
			assertThat(trabajo.esOriginal()).isTrue();
		});
		assertThat(impresora.capturas()).isEmpty();
		assertThat(contar("TICKET_FALLIDO")).isEqualTo(fallidosAntes + 3);

		// Sin reintento automático: FALLIDO no vuelve a la cola (§11.4).
		cola.procesarPendientes();
		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(trabajo -> {
			assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.FALLIDO);
			assertThat(trabajo.intentos()).isEqualTo(1);
		});
		assertThat(impresora.capturas()).isEmpty();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// ------------------------------------------------------------ huérfanos

	@Test
	@Order(5)
	void losHuerfanosViejosSeRecuperanComoFallidoYLosRecientesSeIntactos() {
		String folio = crearOrdenBasica();
		List<TrabajoImpresion> trabajos = trabajosDe(folio);
		long viejo = trabajos.get(0).id();
		long reciente = trabajos.get(1).id();
		long intacto = trabajos.get(2).id();
		// Lo impreso al crear no cuenta: buscamos lo que haga el drenaje.
		impresora.limpiar();

		// Reclamados por un proceso que murió: uno hace 5 minutos y otro
		// hace 30 segundos (reloj congelado, así que el corte es exacto).
		enProceso(viejo, 5 * 60 * 1000L);
		enProceso(reciente, 30 * 1000L);
		long fallidosAntes = contar("TICKET_FALLIDO");

		cola.procesarPendientes();

		// El viejo queda FALLIDO (auditado) y reimprimible; el reciente y el
		// que estaba IMPRESO no se tocan (§11.4, criterio 12).
		assertThat(estadoDe(viejo)).isEqualTo(EstadoTrabajo.FALLIDO);
		assertThat(estadoDe(viejo).esImprimible()).isTrue();
		assertThat(estadoDe(reciente)).isEqualTo(EstadoTrabajo.EN_PROCESO);
		assertThat(estadoDe(intacto)).isEqualTo(EstadoTrabajo.IMPRESO);
		assertThat(contar("TICKET_FALLIDO")).isEqualTo(fallidosAntes + 1);
		assertThat(impresora.capturas()).isEmpty();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// ----------------------------------------------------------- reimpresión

	@Test
	@Order(6)
	void laReimpresionCreaTrabajosNuevosSinTocarLosOriginales() {
		String folio = crearOrdenBasica();
		List<TrabajoImpresion> originales = trabajosDe(folio);
		long reimpresosAntes = contar("TICKET_REIMPRESO");

		for (TicketCopy copia : TicketCopy.values()) {
			ordenes.reimprimirTicket(folio, copia, operador());
		}

		List<TrabajoImpresion> trabajos = trabajosDe(folio);
		assertThat(trabajos).hasSize(6);
		// Los originales quedan intactos...
		assertThat(trabajos.subList(0, 3)).allSatisfy((trabajo) -> {
			assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO);
			assertThat(trabajo.intentos()).isEqualTo(1);
		});
		// ...y las tres reimpresiones apuntan a su original.
		assertThat(trabajos.subList(3, 6)).allSatisfy(trabajo -> {
			assertThat(trabajo.esOriginal()).isFalse();
			assertThat(trabajo.reimpresionDe()).isNotNull();
			assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO);
		});
		assertThat(trabajos.subList(3, 6)).extracting(TrabajoImpresion::reimpresionDe)
			.containsExactlyInAnyOrder(originales.get(0).id(), originales.get(1).id(),
					originales.get(2).id());
		assertThat(contar("TICKET_REIMPRESO")).isEqualTo(reimpresosAntes + 3);

		// Las tres reimpresiones se marcan "REIMPRESIÓN N.º 1" (plan §5.8).
		assertThat(impresora.capturas()).hasSize(6);
		List<FakeTicketPrinter.Captura> reimprimidas = impresora.capturas()
			.stream()
			.filter(captura -> captura.doc().reimpresion() != null)
			.toList();
		assertThat(reimprimidas).hasSize(3);
		assertThat(reimprimidas).allSatisfy(captura -> assertThat(captura.texto())
			.contains("REIMPRESIÓN N.º 1"));

		// Una segunda reimpresión de la misma copia se numerada y se encadena.
		ordenes.reimprimirTicket(folio, TicketCopy.CLIENTE, operador());
		List<TrabajoImpresion> conSegunda = trabajosDe(folio);
		assertThat(conSegunda).hasSize(7);
		TrabajoImpresion segunda = conSegunda.get(6);
		assertThat(segunda.reimpresionDe()).isEqualTo(conSegunda.get(3).id());
		assertThat(impresora.capturas().get(6).texto()).contains("REIMPRESIÓN N.º 2");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(7)
	void laReimpresionExigeUnaCopiaElegible() {
		String folio = crearOrdenBasica();
		long ordenId = ordenId(folio);

		// Sin copias CANASTA no hay nada que reimprimir.
		jdbc.sql("DELETE FROM ticket_impresion WHERE orden_id = :ordenId AND copia = 'CANASTA'")
			.param("ordenId", ordenId)
			.update();
		assertThatThrownBy(
				() -> ordenes.reimprimirTicket(folio, TicketCopy.CANASTA, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no tiene copias CANASTA");

		// Con el último trabajo todavía en cola, tampoco (nunca duplica).
		long cliente = trabajosDe(folio).get(0).id();
		jdbc.sql("UPDATE ticket_impresion SET estado = 'EN_PROCESO' WHERE id = :id")
			.param("id", cliente)
			.update();
		assertThatThrownBy(() -> ordenes.reimprimirTicket(folio, TicketCopy.CLIENTE, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no se puede reimprimir ahora");

		// Y Soporte no reimprime, aunque se salte la capa web (defensa §12).
		assertThatThrownBy(
				() -> ordenes.reimprimirTicket(folio, TicketCopy.CONTROL, soporte()))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("reimprimir");
	}

	// --------------------------------------------------------- limitación F1

	@Test
	@Order(8)
	void editarTrasImprimirNoCreaOriginalesNuevos() {
		String folio = crearOrdenBasica();
		assertThat(trabajosDe(folio)).hasSize(3);
		impresora.limpiar();
		long impresosAntes = contar("TICKET_IMPRESO");

		// La edición re-resuelve los precios (ADR-052) pero el índice
		// parcial impide nuevas originales: la vía es la reimpresión.
		Servicio lavado = servicio("LAVADO");
		ordenes.editar(folio,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 5000,
						1, "Lavado 5 kg")),
				operador());

		List<TrabajoImpresion> trabajos = trabajosDe(folio);
		assertThat(trabajos).hasSize(3);
		assertThat(trabajos).allSatisfy(TrabajoImpresion::esOriginal);
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes);
		assertThat(impresora.capturas()).isEmpty();

		// La reimpresión sí refleja el total nuevo, porque el documento se
		// construye desde la orden persistida.
		ordenes.reimprimirTicket(folio, TicketCopy.CLIENTE, operador());
		assertThat(impresora.capturas()).hasSize(1);
		assertThat(impresora.capturas().get(0).doc().total()).isEqualTo("$100.00");
	}

	// -------------------------------------------------------------- documento

	@Test
	@Order(9)
	void elDocumentoSeConstruyeConElNegocioElClienteElOperadorYElPlanchado() {
		// Sin fila de negocio, el encabezado usa el respaldo neutro (ADR-045).
		String basica = crearOrdenBasica();
		assertThat(impresora.capturas().get(0).doc().negocio().nombre())
			.isEqualTo("Lava-Control");

		negocio.guardar(new DatosNegocio("Lava Limpia Sintética", "Calle Sintética #10",
				"5550001111", "Lema sintético"), AHORA);

		Servicio planchado = servicio("PLANCHADO");
		Servicio especial = servicio("PLANCHADO_ESPECIAL");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(planchado.id(),
								variante(planchado, "Normal").id(), 3, 0, 1, "Planchado 3 piezas",
								null, 0),
						new LineaSolicitada(planchado.id(),
								variante(planchado, "Grande").id(), 1, 0, 1, "Planchado 1 grande",
								null, 0),
						new LineaSolicitada(especial.id(), variante(especial, "Único").id(), 1, 0,
								1, "Planchado especial", "Sin manchas", 0)),
				null, null, operador());

		TicketDoc documento = impresora.capturas()
			.stream()
			.filter(captura -> captura.doc().folio().equals(folio))
			.findFirst()
			.orElseThrow()
			.doc();

		// Negocio, cliente, operador y estado, ya resueltos (§11.3).
		assertThat(documento.negocio().nombre()).isEqualTo("Lava Limpia Sintética");
		assertThat(documento.negocio().direccion()).isEqualTo("Calle Sintética #10");
		assertThat(documento.clienteNombre()).isEqualTo("Cliente de Prueba");
		assertThat(documento.clienteTelefono()).isEqualTo("5551234567");
		assertThat(documento.operador()).isEqualTo("Ana");
		assertThat(documento.estado()).isEqualTo("Recibida");
		assertThat(documento.fecha()).isEqualTo("15/06/2026");
		assertThat(documento.hora()).isEqualTo("10:00");

		// Importes ya formateados y consistentes con la orden persistida,
		// sin centavos sueltos (§11.3): total igual a subtotal porque el IVA
		// va incluido (§7.3).
		com.lavacontrol.order.Orden persistida = ordenes.porFolio(folio, operador());
		Formato formato = new Formato();
		assertThat(documento.total()).isEqualTo(formato.pesos(persistida.total().centavos()));
		assertThat(documento.iva()).isEqualTo(formato.pesos(persistida.iva().centavos()));
		assertThat(documento.total()).isEqualTo(formato.pesos(persistida.subtotal().centavos()));
		assertThat(documento.lineas()).hasSize(3);
		assertThat(documento.lineas().get(0).descripcion()).isEqualTo("Planchado 3 piezas");
		assertThat(documento.lineas().get(0).cantidad()).isEqualTo("× 3");
		assertThat(documento.lineas().get(0).subtotal())
			.isEqualTo(formato.pesos(persistida.items().get(0).subtotal().centavos()));

		// Detalle de planchado para CONTROL; el cliente de prueba viaja sin
		// dirección y sin cargo de domicilio (ADR-055).
		assertThat(documento.planchado()).isEqualTo(new TicketDoc.Planchado(3, 1, 1));
		assertThat(documento.clienteDireccion()).isEmpty();
		assertThat(documento.domicilioCentavos()).isZero();
		assertThat(documento.fechaEntrega()).isNull();
		assertThat(documento.reimpresion()).isNull();

		// La línea de lavado sigue llevando su kilaje como cantidad.
		assertThat(impresora.capturas().get(0).doc().lineas().get(0).cantidad())
			.isEqualTo("6.2 kg");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// ------------------------------------------------- edición y tickets (H-1)

	@Test
	@Order(10)
	void editarEliminandoLaCosturaEncolaLasTresCopias() {
		Servicio lavado = servicio("LAVADO");
		Servicio costura = servicio("COSTURA");
		LineaSolicitada lavadoLinea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado 6.2 kg");
		String folio = ordenes.crear(clienteId,
				List.of(lavadoLinea, new LineaSolicitada(costura.id(), null, 1, 0, 1,
						"Costura de falda", null, 15000)),
				null, null, operador());
		assertThat(trabajosDe(folio)).isEmpty();

		// La edición quita la costura: ya no queda pendiente →3 copias.
		ordenes.editar(folio, List.of(lavadoLinea), operador());

		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(
				trabajo -> assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO));
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(11)
	void editarConservandoCosturaPendienteNoEncola() {
		Servicio costura = servicio("COSTURA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de falda", null,
						15000),
						new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de blusa", null,
								8000)),
				null, null, operador());
		assertThat(trabajosDe(folio)).isEmpty();

		// La edición conserva una costura pendiente: no se imprime nada.
		ordenes.editar(folio,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de blusa", null,
						8000)),
				operador());

		assertThat(trabajosDe(folio)).isEmpty();
		assertThat(impresora.capturas()).isEmpty();
	}

	// ------------------------------------------ confirmación del marcado (M-1, M-2)

	@Test
	@Order(12)
	void unFalloAlMarcarImpresoNoAuditaFalloNiRepiteLaImpresion() {
		long impresosAntes = contar("TICKET_IMPRESO");
		long fallidosAntes = contar("TICKET_FALLIDO");
		// M-2: el repositorio falla al confirmar DESPUÉS de imprimir.
		doThrow(new IllegalStateException("fallo simulado al marcar impreso"))
			.when(repositorio)
			.marcarImpreso(anyLong(), anyLong());

		String folio = crearOrdenBasica();

		// La impresión salió (3 capturas), pero sin evento IMPRESO ni FALLIDO:
		// el trabajo queda EN_PROCESO y lo recuperará la limpieza de huérfanos.
		assertThat(impresora.capturas()).hasSize(3);
		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(trabajo -> assertThat(trabajo.estado())
			.isEqualTo(EstadoTrabajo.EN_PROCESO));
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes);
		assertThat(contar("TICKET_FALLIDO")).isEqualTo(fallidosAntes);
		assertThat(cadena.verificarCadena()).isEmpty();

		// Un segundo drenaje no vuelve a imprimir: no hay nada PENDIENTE.
		cola.procesarPendientes();
		assertThat(impresora.capturas()).hasSize(3);

		org.mockito.Mockito.reset(repositorio);
	}

	@Test
	@Order(13)
	void cuandoElMarcaImpresoNoTomaFilasNoSeAudita() {
		long impresosAntes = contar("TICKET_IMPRESO");
		// M-1: el UPDATE no toma la fila (0 filas): se registra y NO se audita.
		doReturn(0).when(repositorio).marcarImpreso(anyLong(), anyLong());

		String folio = crearOrdenBasica();

		assertThat(impresora.capturas()).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(trabajo -> assertThat(trabajo.estado())
			.isEqualTo(EstadoTrabajo.EN_PROCESO));
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes);
		assertThat(cadena.verificarCadena()).isEmpty();

		org.mockito.Mockito.reset(repositorio);
	}

	// ---------------------------------------------------- arranque (M-4)

	@Test
	@Order(14)
	void arrancarRecuperaLosHuerfanosConAuditoriaSinActor() {
		String folio = crearOrdenBasica();
		long trabajo = trabajosDe(folio).get(0).id();
		enProceso(trabajo, 5 * 60 * 1000L);
		long fallidosAntes = contar("TICKET_FALLIDO");

		// El evento de aplicación lista invoca exactamente este método; aquí
		// el reloj ya está stubbeado (patrón del harness).
		cola.arrancar();

		assertThat(estadoDe(trabajo)).isEqualTo(EstadoTrabajo.FALLIDO);
		assertThat(estadoDe(trabajo).esImprimible()).isTrue();
		assertThat(contar("TICKET_FALLIDO")).isEqualTo(fallidosAntes + 1);
		// Actor nulo (no hay usuario detrás de la recuperación) y motivo
		// explícito (L9).
		assertThat(auditoria.buscar("TICKET", "TICKET_FALLIDO", null, null, null, 50, 0))
			.anySatisfy(fila -> {
				assertThat(fila.evento().actorId()).isNull();
				assertThat(fila.evento().despues()).contains("Proceso interrumpido.");
			});
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	// ----------------------------------------------------- idempotencia (LOW-8)

	@Test
	@Order(15)
	void encolarDosVecesNoDuplicaLosOriginales() {
		String folio = crearOrdenBasica();
		long ordenId = ordenId(folio);

		cola.encolar(ordenId, operadorId);
		cola.encolar(ordenId, operadorId);

		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(TrabajoImpresion::esOriginal);
	}

	@Test
	@Order(16)
	void autorizarUnaDeDosCosturasNoEncola() {
		Servicio costura = servicio("COSTURA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de falda", null,
						15000),
						new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de blusa", null,
								8000)),
				null, null, operador());
		assertThat(trabajosDe(folio)).isEmpty();

		// La primera sigue dejando una pendiente: no se imprime nada.
		ordenes.autorizarCostura(folio, 1, administrador());
		assertThat(trabajosDe(folio)).isEmpty();

		// La segunda es la última: ahí sí se encolan las tres copias.
		ordenes.autorizarCostura(folio, 2, administrador());
		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(
				trabajo -> assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO));
	}

	@Test
	@Order(17)
	void unTrabajoYaReclamadoNoSeImprime() {
		long impresosAntes = contar("TICKET_IMPRESO");
		// LOW-8: el claim no toma la fila (otro proceso la tomó):0 impresiones.
		doReturn(0).when(repositorio).reclamar(anyLong(), anyLong());

		String folio = crearOrdenBasica();

		assertThat(impresora.capturas()).isEmpty();
		assertThat(trabajosDe(folio)).allSatisfy(trabajo -> assertThat(trabajo.estado())
			.isEqualTo(EstadoTrabajo.PENDIENTE));
		assertThat(contar("TICKET_IMPRESO")).isEqualTo(impresosAntes);

		org.mockito.Mockito.reset(repositorio);
		cola.procesarPendientes();
		assertThat(impresora.capturas()).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(
				trabajo -> assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO));
	}

	@Test
	@Order(18)
	void procesarPendientesDrenaTodosLosTrabajosSinTope() {
		String folio = crearOrdenBasica();
		long ordenId = ordenId(folio);
		long clienteOriginal = trabajosDe(folio).get(0).id();
		//102 reimpresiones PENDIENTE además de los3 originales: el índice
		// parcial solo limita los originales y una pasada debe drenarlas a
		// todas, sin el tope artificial de100.
		for (int i = 0; i < 102; i++) {
			jdbc.sql("""
					INSERT INTO ticket_impresion
						(orden_id, copia, estado, intentos, usuario_id, reimpresion_de, creado_at)
					VALUES (:ordenId, 'CLIENTE', 'PENDIENTE', 0, :usuarioId, :original, :creadoAt)
					""")
				.param("ordenId", ordenId)
				.param("usuarioId", operadorId)
				.param("original", clienteOriginal)
				.param("creadoAt", AHORA.toEpochMilli())
				.update();
		}

		cola.procesarPendientes();

		assertThat(trabajosDe(folio)).hasSize(105);
		assertThat(trabajosDe(folio)).allSatisfy(
				trabajo -> assertThat(trabajo.estado()).isEqualTo(EstadoTrabajo.IMPRESO));
		assertThat(contarPendientes(ordenId)).isZero();
		assertThat(impresora.capturas()).hasSize(105);
	}

	@Test
	@Order(19)
	void cuandoElMarcaFallidoNoTomaFilasNoSeAudita() {
		long fallidosAntes = contar("TICKET_FALLIDO");
		impresora.fallarTodo();
		// M-1 también en el fallo de impresión:0 filas → sin evento FALLIDO.
		doReturn(0).when(repositorio).marcarFallido(anyLong());

		String folio = crearOrdenBasica();

		assertThat(impresora.capturas()).isEmpty();
		assertThat(trabajosDe(folio)).hasSize(3);
		assertThat(trabajosDe(folio)).allSatisfy(trabajo -> assertThat(trabajo.estado())
			.isEqualTo(EstadoTrabajo.EN_PROCESO));
		assertThat(contar("TICKET_FALLIDO")).isEqualTo(fallidosAntes);
		assertThat(cadena.verificarCadena()).isEmpty();

		org.mockito.Mockito.reset(repositorio);
	}

	@Test
	@Order(20)
	void alRecuperarUnHuerfanoSinFilasNoSeAudita() {
		String folio = crearOrdenBasica();
		long trabajo = trabajosDe(folio).get(0).id();
		enProceso(trabajo, 5 * 60 * 1000L);
		long fallidosAntes = contar("TICKET_FALLIDO");
		// M-1 también en la recuperación:0 filas → sin evento FALLIDO y el
		// trabajo sigue intacto en EN_PROCESO.
		doReturn(0).when(repositorio).marcarFallido(anyLong());

		cola.arrancar();

		assertThat(estadoDe(trabajo)).isEqualTo(EstadoTrabajo.EN_PROCESO);
		assertThat(contar("TICKET_FALLIDO")).isEqualTo(fallidosAntes);
		assertThat(cadena.verificarCadena()).isEmpty();

		org.mockito.Mockito.reset(repositorio);
	}

	// --------------------------------------------------------------- apoyo

	private String crearOrdenBasica() {
		Servicio lavado = servicio("LAVADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
						2, "Lavado 6.2 kg")),
				null, null, operador());
	}

	private List<TrabajoImpresion> trabajosDe(String folio) {
		return cola.trabajosDe(ordenId(folio));
	}

	private long ordenId(String folio) {
		return jdbc.sql("SELECT id FROM orden WHERE folio = :folio")
			.param("folio", folio)
			.query(Long.class)
			.single();
	}

	/** Pone un trabajo en {@code EN_PROCESO} reclamado hace {@code hace} ms. */
	private void enProceso(long trabajoId, long hace) {
		jdbc.sql("""
				UPDATE ticket_impresion
				SET estado = 'EN_PROCESO', claimado_at = :claimado
				WHERE id = :id
				""")
			.param("id", trabajoId)
			.param("claimado", AHORA.toEpochMilli() - hace)
			.update();
	}

	private EstadoTrabajo estadoDe(long trabajoId) {
		String estado = jdbc.sql("SELECT estado FROM ticket_impresion WHERE id = :id")
			.param("id", trabajoId)
			.query(String.class)
			.single();
		return EstadoTrabajo.valueOf(estado);
	}

	private long contar(String accion) {
		return auditoria.contar("TICKET", accion, null, null, null);
	}

	private long contarPendientes(long ordenId) {
		return jdbc.sql("""
				SELECT COUNT(*) FROM ticket_impresion
				WHERE orden_id = :ordenId AND estado = 'PENDIENTE'
				""")
			.param("ordenId", ordenId)
			.query(Long.class)
			.single();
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

	private Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

	private Usuario operador() {
		return usuarios.porId(operadorId).orElseThrow();
	}

	private Usuario soporte() {
		return usuarios.porUsername("soporte.uno").orElseGet(() -> {
			long id = usuariosServicio.crear("soporte.uno", CLAVE, CLAVE, "Sofi", Rol.SOPORTE,
					adminId);
			return usuarios.porId(id).orElseThrow();
		});
	}

}
