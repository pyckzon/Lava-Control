package com.lavacontrol.order;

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
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.Peso;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.LavaDomicilioProperties;
import com.lavacontrol.ticket.TicketDoc;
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
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Órdenes contra SQLite en archivo (spec §8, §9, §10 y §16.2): folio
 * consecutivo y cambio de año con el reloj congelado en la zona del negocio,
 * alta con los mismos totales que {@code CalculadoraOrden}, rollback real si
 * falla un ítem, la máquina de estados con su auditoría y la guarda de la
 * costura pendiente. Los precios salen del catálogo sembrado en {@code V2} y
 * {@code V7}; los datos son sintéticos.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionOrdenTest {

	private static final String CLAVE = "clave-segura-12";

	/** 10:00 en America/Mexico_City; el año del folio sale de esta zona. */
	private static final Instant AHORA = Instant.parse("2026-06-15T16:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	/** Reloj congelado: ningún cálculo depende de la hora del sistema. */
	@MockitoBean
	private Reloj reloj;

	/** Espía real para forzar un fallo al guardar un ítem (rollback de §8). */
	@MockitoSpyBean
	private JdbcOrdenRepository repositorio;

	@Autowired
	private OrdenService ordenes;

	@Autowired
	private CatalogoRepository catalogo;

	@Autowired
	private ClienteService clientes;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private UsuarioService usuariosServicio;

	/** Espía también para el fallo de auditoría tras insertar los ítems. */
	@MockitoSpyBean
	private AuditoriaRepository auditoria;

	@Autowired
	private AuditoriaService cadena;

	@Autowired
	private JdbcClient jdbc;

	/** Parámetros de la fórmula: una prueba los cambia y los restaura. */
	@Autowired
	private LavaDomicilioProperties domicilio;

	/** Fábrica del documento de ticket: se lee lo que se imprimiría (§11.3). */
	@Autowired
	private OrdenTicketDocFactory tickets;

	private long adminId;
	private long operadorId;
	private long soporteId;
	private long clienteId;

	@BeforeEach
	void preparar() {
		when(reloj.ahora()).thenReturn(AHORA);
		if (usuarios.contarTodos() == 0) {
			adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			operadorId = usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana",
					Rol.OPERADOR, adminId);
			soporteId = usuariosServicio.crear("soporte.uno", CLAVE, CLAVE, "Sofi",
					Rol.SOPORTE, adminId);
		}
		else {
			adminId = usuarios.porUsername("duenio").orElseThrow().id();
			operadorId = usuarios.porUsername("operadora.uno").orElseThrow().id();
			soporteId = usuarios.porUsername("soporte.uno").orElseThrow().id();
		}
		if (clientes.coincidencias("5551234567").isEmpty()) {
			clienteId = clientes.crear("Cliente de Prueba", "5551234567", "", "", false,
					operador());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	// -------------------------------------------------------------- folios

	@Test
	@Order(1)
	void losFoliosSonConsecutivosConElFormatoLavAnioNumero() {
		String primera = crearOrdenBasica();
		String segunda = crearOrdenBasica();

		assertThat(primera).isEqualTo("LAV-2026-000001");
		assertThat(segunda).isEqualTo("LAV-2026-000002");
	}

	// --------------------------------------------------------------- alta

	@Test
	@Order(2)
	void laAltaGuardaLosMismosTotalesQueLaCalculadora() {
		Servicio lavado = servicio("LAVADO");
		Servicio planchado = servicio("PLANCHADO");
		Servicio costura = servicio("COSTURA");
		List<LineaSolicitada> lineas = List.of(
				new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200, 2,
						"Lavado 6.2 kg", "Sin manchas", 0),
				new LineaSolicitada(planchado.id(), variante(planchado, "Normal").id(), 3, 0, 1,
						"Planchado 3 piezas", null, 0),
				new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de falda", null, 15000));

		String folio = ordenes.crear(clienteId, lineas, LocalDate.parse("2026-06-20"),
				"Recoger por la tarde", operador());
		Orden orden = ordenes.porFolio(folio, operador());

		// Totales: iguales a los de la calculadora pura y a los esperados.
		OrdenCalculada esperada = CalculadoraOrden.calcular(List.of(
				new LineaOrden(lavado, variante(lavado, "Normal"), 1, new Peso(6200), 0),
				new LineaOrden(planchado, variante(planchado, "Normal"), 3, Peso.CERO, 0),
				new LineaOrden(costura, null, 1, Peso.CERO, 15000)));
		assertThat(orden.subtotal()).isEqualTo(esperada.subtotal());
		assertThat(orden.iva()).isEqualTo(esperada.iva());
		assertThat(orden.total()).isEqualTo(esperada.total());
		assertThat(orden.subtotal()).isEqualTo(new Dinero(31900));
		assertThat(orden.iva()).isEqualTo(new Dinero(4400));
		assertThat(orden.total()).isEqualTo(new Dinero(31900));
		assertThat(orden.ahorro()).isEqualTo(Dinero.CERO);
		assertThat(orden.domicilio()).isEqualTo(Dinero.CERO);
		assertThat(orden.anticipo()).isEqualTo(Dinero.CERO);
		assertThat(orden.saldo()).isEqualTo(new Dinero(31900));
		assertThat(orden.estado()).isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(orden.creadoPor()).isEqualTo(operadorId);
		assertThat(orden.fechaEntregaEstimada()).isEqualTo(LocalDate.parse("2026-06-20"));
		assertThat(orden.notas()).isEqualTo("Recoger por la tarde");

		assertThat(orden.items()).hasSize(3);
		OrdenItem lavadoItem = item(orden, 1);
		assertThat(lavadoItem.servicioId()).isEqualTo(lavado.id());
		assertThat(lavadoItem.varianteId()).isEqualTo(variante(lavado, "Normal").id());
		assertThat(lavadoItem.subtotal()).isEqualTo(new Dinero(12400));
		assertThat(lavadoItem.subtotal()).isEqualTo(esperada.lineas().get(0).subtotal());
		assertThat(lavadoItem.iva()).isEqualTo(esperada.lineas().get(0).iva());
		assertThat(lavadoItem.precioUnitario()).isEqualTo(new Dinero(2000));
		assertThat(lavadoItem.pesoFacturable()).isEqualTo(new Peso(6200));
		assertThat(lavadoItem.peso()).isEqualTo(new Peso(6200));
		assertThat(lavadoItem.cantidad()).isEqualTo(1);
		assertThat(lavadoItem.cargas()).isEqualTo(2);
		assertThat(lavadoItem.observaciones()).isEqualTo("Sin manchas");
		assertThat(lavadoItem.autorizadoPor()).isEqualTo(operadorId);

		OrdenItem planchadoItem = item(orden, 2);
		assertThat(planchadoItem.subtotal()).isEqualTo(new Dinero(4500));
		assertThat(planchadoItem.iva()).isEqualTo(esperada.lineas().get(1).iva());
		assertThat(planchadoItem.precioUnitario())
			.isEqualTo(Dinero.CERO);
		assertThat(planchadoItem.pesoFacturable()).isEqualTo(Peso.CERO);
		assertThat(planchadoItem.autorizadoPor()).isEqualTo(operadorId);

		OrdenItem costuraItem = item(orden, 3);
		assertThat(costuraItem.subtotal()).isEqualTo(new Dinero(15000));
		assertThat(costuraItem.precioUnitario()).isEqualTo(new Dinero(15000));
		assertThat(costuraItem.varianteId()).isNull();
		// La costura queda pendiente de autorización (§10).
		assertThat(costuraItem.autorizadoPor()).isNull();

		assertThat(auditoria.contar("ORDEN", "ORDEN_CREADA", null, null, null)).isEqualTo(3);
		// El evento lleva el folio como entidad_id y el total en el después.
		assertThat(auditoria.buscar("ORDEN", "ORDEN_CREADA", null, null, null, 50, 0))
			.anySatisfy(fila -> {
				assertThat(fila.evento().entidad()).isEqualTo("ORDEN");
				assertThat(fila.evento().entidadId()).isEqualTo(folio);
				assertThat(fila.evento().despues()).contains(folio)
					.contains("total_centavos")
					.contains("RECIBIDA");
			});
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(3)
	void elAnioDelFolioSaleDeLaZonaDelNegocioYLaSecuenciaSeReinicia() {
		// 31-dic 23:59 en America/Mexico_City: sigue siendo 2026.
		when(reloj.ahora()).thenReturn(Instant.parse("2027-01-01T05:59:59Z"));
		String ultimaDe2026 = crearOrdenBasica();
		assertThat(ultimaDe2026).isEqualTo("LAV-2026-000004");

		// 1-ene 00:01 en la zona del negocio: año nuevo, secuencia reiniciada.
		when(reloj.ahora()).thenReturn(Instant.parse("2027-01-01T06:01:00Z"));
		String primeraDe2027 = crearOrdenBasica();
		assertThat(primeraDe2027).isEqualTo("LAV-2027-000001");
		assertThat(ordenes.porFolio(primeraDe2027, operador()).creadoAt())
			.isEqualTo(Instant.parse("2027-01-01T06:01:00Z"));

		// Sería 1-ene en UTC, pero en México todavía es 31-dic de 2026.
		when(reloj.ahora()).thenReturn(Instant.parse("2027-01-01T05:00:00Z"));
		assertThat(crearOrdenBasica()).isEqualTo("LAV-2026-000005");
	}

	// ---------------------------------------------------------- validaciones

	@Test
	@Order(4)
	void lasLineasInvalidasSeRechazanSinConsumirFolio() {
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");
		VarianteServicio ajena = variante(servicio("EDREDON"), "Kingsize");

		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, -100, 1, "x")), null, null,
				operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("peso");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 0, "x")), null, null,
				operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("cargas");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 1, "   ")), null,
				null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("descripción");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 1, null)), null,
				null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("descripción");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(999_999, normal.id(), 1, 6200, 1, "x")), null, null,
				operador()))
			.isInstanceOf(NoEncontradoException.class)
			.hasMessageContaining("Servicio");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), 999_999L, 1, 6200, 1, "x")), null, null,
				operador()))
			.isInstanceOf(NoEncontradoException.class)
			.hasMessageContaining("Variante");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), ajena.id(), 1, 6200, 1, "x")), null, null,
				operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no pertenece");
		assertThatThrownBy(() -> ordenes.crear(clienteId, List.of(), null, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("al menos una línea");
		assertThatThrownBy(() -> ordenes.crear(999_999,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 1, "x")), null, null,
				operador()))
			.isInstanceOf(NoEncontradoException.class)
			.hasMessageContaining("Cliente");
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 1, "x")), null, null,
				soporte()))
			.isInstanceOf(AccesoDenegadoException.class);
		assertThatThrownBy(() -> ordenes.porFolio("LAV-2026-999999", operador()))
			.isInstanceOf(NoEncontradoException.class);

		// Ningún rechazo consumió número de folio: la siguiente alta sigue
		// en el consecutivo que tocaba.
		assertThat(crearOrdenBasica()).isEqualTo("LAV-2026-000006");
	}

	// -------------------------------------------------------------- rollback

	@Test
	@Order(5)
	void siFallaUnItemSeRevocanLaOrdenElFolioYLaAuditoria() {
		String primera = crearOrdenBasica();
		long ordenesGuardadas = contarOrdenes();
		long creadas = auditoria.contar("ORDEN", "ORDEN_CREADA", null, null, null);

		doThrow(new IllegalStateException("fallo simulado al guardar el ítem"))
			.when(repositorio)
			.insertarItem(argThat(item -> item.descripcion().contains("FALLA")));

		assertThatThrownBy(() -> crearConDescripcion("FALLA a propósito"))
			.isInstanceOf(IllegalStateException.class);

		// Sin orden huérfana, sin evento y sin folio consumido.
		assertThat(contarOrdenes()).isEqualTo(ordenesGuardadas);
		assertThat(auditoria.contar("ORDEN", "ORDEN_CREADA", null, null, null)).isEqualTo(creadas);
		assertThat(cadena.verificarCadena()).isEmpty();

		// La secuencia no avanzó: la siguiente alta reutiliza el número.
		String segunda = crearOrdenBasica();
		assertThat(numero(segunda)).isEqualTo(numero(primera) + 1);
	}

	// --------------------------------------------------------------- estados

	@Test
	@Order(6)
	void laOrdenRecorreRecibidaEnProcesoListaConAuditoria() {
		String folio = crearOrdenBasica();

		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);

		Orden lista = ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		assertThat(lista.estado()).isEqualTo(EstadoOrden.LISTA);
		assertThat(lista.version()).isPositive();

		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null)).isEqualTo(2);
		var eventos = auditoria.buscar("ORDEN", "ORDEN_ESTADO", null, null, null, 50, 0);
		assertThat(eventos).anySatisfy(fila -> {
			assertThat(fila.evento().antes()).contains("RECIBIDA");
			assertThat(fila.evento().despues()).contains("EN_PROCESO");
		});
		assertThat(eventos).anySatisfy(fila -> {
			assertThat(fila.evento().antes()).contains("EN_PROCESO");
			assertThat(fila.evento().despues()).contains("LISTA");
		});
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(7)
	void laCosturaPendienteBloqueaElAvanceAEnProceso() {
		String folio = crearConCostura();
		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null);

		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("pendientes de autorización");
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null))
			.isEqualTo(eventosAntes);

		// El administrador autoriza la línea (el flujo completo de §10 llega
		// en otro subcorte): se simula escribiendo autorizado_por.
		autorizarCostura(folio, adminId);

		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(8)
	void cancelarExigeAdministradorYMotivoSinBorrarLaOrden() {
		String folio = crearOrdenBasica();
		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null);

		assertThatThrownBy(() -> ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "daño",
				operador()))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("cancelar");
		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "  ", administrador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("motivo");

		Orden cancelada = ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA,
				"El cliente no recogió", administrador());
		assertThat(cancelada.estado()).isEqualTo(EstadoOrden.CANCELADA);

		// No borra la orden ni sus líneas.
		Orden leida = ordenes.porFolio(folio, operador());
		assertThat(leida.estado()).isEqualTo(EstadoOrden.CANCELADA);
		assertThat(leida.items()).hasSize(1);
		assertThat(leida.items().get(0).subtotal()).isEqualTo(new Dinero(12400));

		// Y es terminal.
		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, administrador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("terminal");

		// El evento de cancelación lleva el motivo en el después.
		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null))
			.isEqualTo(eventosAntes + 1);
		var cancelaciones = auditoria.buscar("ORDEN", "ORDEN_ESTADO", null, null, null, 50, 0)
			.stream()
			.filter(fila -> fila.evento().despues().contains("CANCELADA"))
			.toList();
		assertThat(cancelaciones).hasSize(1);
		assertThat(cancelaciones.get(0).evento().despues()).contains("El cliente no recogió");
		assertThat(cadena.verificarCadena()).isEmpty();

		// No reutiliza el folio cancelado.
		String nueva = crearOrdenBasica();
		assertThat(nueva).isNotEqualTo(folio);
		assertThat(numero(nueva)).isEqualTo(numero(folio) + 1);
	}

	@Test
	@Order(9)
	void elReprocesoEsSoloDelAdministrador() {
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());

		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador()))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("reproceso");

		Orden reprocesada = ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null,
				administrador());
		assertThat(reprocesada.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		// 0 al crear → 1 EN_PROCESO → 2 LISTA → 3 reproceso.
		assertThat(reprocesada.version()).isEqualTo(3);
		assertThat(auditoria.buscar("ORDEN", "ORDEN_ESTADO", null, null, null, 100, 0))
			.anySatisfy(fila -> {
				assertThat(fila.evento().antes()).contains("LISTA");
				assertThat(fila.evento().despues()).contains("EN_PROCESO");
				assertThat(fila.evento().actorId()).isEqualTo(adminId);
			});
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(10)
	void entregarExigeSaldoCeroQueEnFaseUnoNoSeAlcanza() {
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());

		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.ENTREGADA, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("saldo 0");
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.LISTA);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(11)
	void elAdministradorTambienPuedeCapturarUnaOrden() {
		Servicio lavado = servicio("LAVADO");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 5000, 1,
						"Lavado mínimo")),
				null, null, administrador());

		Orden orden = ordenes.porFolio(folio, administrador());
		assertThat(orden.creadoPor()).isEqualTo(adminId);
		assertThat(orden.total()).isEqualTo(new Dinero(10000));
	}

	@Test
	@Order(12)
	void cambiarEstadoConFolioInexistenteRespondeNoEncontrado() {
		assertThatThrownBy(
				() -> ordenes.cambiarEstado("LAV-2026-999999", EstadoOrden.EN_PROCESO, null,
						operador()))
			.isInstanceOf(NoEncontradoException.class)
			.hasMessageContaining("Orden no encontrada");
	}

	@Test
	@Order(13)
	void unaOrdenSinLineasNoPasaAListas() {
		// La guarda de §9 se carga de la base: si la orden no tiene ítems,
		// no avanza (aquí se simula un estado inconsistente borrando los
		// ítems de una orden ya en proceso).
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		jdbc.sql("""
				DELETE FROM orden_item
				WHERE orden_id = (SELECT id FROM orden WHERE folio = :folio)
				""")
			.param("folio", folio)
			.update();

		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no tiene líneas");
		assertThat(ordenes.porFolio(folio, operador()).estado()).isEqualTo(EstadoOrden.EN_PROCESO);
	}

	@Test
	@Order(14)
	void laCosturaPendienteTambienBloqueaElPasoAListas() {
		String folio = crearConCostura();
		autorizarCostura(folio, adminId);
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null);

		// La línea vuelve a quedar sin autorizar (por ejemplo, un rechazo).
		autorizarCostura(folio, null);

		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("pendientes de autorización");
		// Sin cambio de estado y sin evento.
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null))
			.isEqualTo(eventosAntes);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(15)
	void elBloqueoOptimistaRechazaSiLaVersionNoCoincide() {
		String folio = crearOrdenBasica();
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.version()).isZero();

		// El UPDATE exige la versión leída: con otra versión no toca nada.
		assertThat(repositorio.actualizarEstado(orden.id(), EstadoOrden.EN_PROCESO,
				reloj.ahora().toEpochMilli(), 1)).isZero();
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);

		// El servicio convierte las 0 filas en conflicto (409 en la capa web).
		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null);
		doReturn(0).when(repositorio)
			.actualizarEstado(anyLong(), any(EstadoOrden.class), anyLong(), anyInt());

		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador()))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("cambió");
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null))
			.isEqualTo(eventosAntes);
	}

	@Test
	@Order(16)
	void unClienteInactivoNoAceptaOrdenesNuevas() {
		long bajaId = clientes.crear("Cliente Baja", "5559876543", "", "", false, operador());
		clientes.desactivar(bajaId, administrador());
		Servicio lavado = servicio("LAVADO");

		assertThatThrownBy(() -> ordenes.crear(bajaId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
						2, "Lavado")),
				null, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("desactivado");
	}

	@Test
	@Order(17)
	void laOrdenSeEntregaCuandoElSaldoEsCero() {
		String folio = crearOrdenBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		long eventosAntes = auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null);

		// Fase 1 no tiene pagos: se simula la orden con saldo 0.
		jdbc.sql("UPDATE orden SET saldo_centavos = 0 WHERE folio = :folio")
			.param("folio", folio)
			.update();

		Orden entregada = ordenes.cambiarEstado(folio, EstadoOrden.ENTREGADA, null, operador());
		assertThat(entregada.estado()).isEqualTo(EstadoOrden.ENTREGADA);
		// 0 al crear → 1 EN_PROCESO → 2 LISTA → 3 ENTREGADA.
		assertThat(entregada.version()).isEqualTo(3);
		assertThat(auditoria.contar("ORDEN", "ORDEN_ESTADO", null, null, null))
			.isEqualTo(eventosAntes + 1);
		assertThat(auditoria.buscar("ORDEN", "ORDEN_ESTADO", null, null, null, 100, 0))
			.anySatisfy(fila -> {
				assertThat(fila.evento().antes()).contains("LISTA");
				assertThat(fila.evento().despues()).contains("ENTREGADA");
			});
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(18)
	void elSnapshotDelPrecioNoCambiaSiElCatalogoCambia() {
		Servicio lavado = servicio("LAVADO");
		VarianteServicio normal = variante(lavado, "Normal");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), normal.id(), 1, 6200, 2, "Lavado 6.2 kg")),
				null, null, operador());
		assertThat(ordenes.porFolio(folio, operador()).total()).isEqualTo(new Dinero(12400));

		// El administrador cambia el precio en el catálogo.
		jdbc.sql("UPDATE servicio_variante SET precio_centavos = 9999 WHERE id = :id")
			.param("id", normal.id())
			.update();

		Orden despues = ordenes.porFolio(folio, operador());
		assertThat(despues.total()).isEqualTo(new Dinero(12400));
		assertThat(despues.items().get(0).subtotal()).isEqualTo(new Dinero(12400));
		assertThat(despues.items().get(0).precioUnitario()).isEqualTo(new Dinero(2000));

		// Se restaura el precio para no afectar a las pruebas siguientes.
		jdbc.sql("UPDATE servicio_variante SET precio_centavos = 2000 WHERE id = :id")
			.param("id", normal.id())
			.update();
	}

	@Test
	@Order(19)
	void laOrdenDeTresKilosGuardaElMinimoDeCincoKilos() {
		Servicio lavado = servicio("LAVADO");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 3000, 1,
						"Lavado 3 kg")),
				null, null, operador());

		Orden orden = ordenes.porFolio(folio, operador());
		OrdenItem item = orden.items().get(0);
		// 3 kg → peso facturable 5000 g → 2000 × 5000 / 1000 = $100.00.
		assertThat(item.peso()).isEqualTo(new Peso(3000));
		assertThat(item.pesoFacturable()).isEqualTo(new Peso(5000));
		assertThat(item.subtotal()).isEqualTo(new Dinero(10000));
		assertThat(orden.total()).isEqualTo(new Dinero(10000));

		// Y tal como queda guardado en la columna.
		Integer facturable = jdbc.sql("""
				SELECT peso_facturable_gramos FROM orden_item
				WHERE orden_id = (SELECT id FROM orden WHERE folio = :folio)
				""")
			.param("folio", folio)
			.query(Integer.class)
			.single();
		assertThat(facturable).isEqualTo(5000);
	}

	@Test
	@Order(20)
	void siLaAuditoriaFallaTrasInsertarLosItemsSeRevocaTodo() {
		long ordenesGuardadas = contarOrdenes();
		long creadas = auditoria.contar("ORDEN", "ORDEN_CREADA", null, null, null);
		int secuencia = ultimoNumeroDeFolio(2026);

		doThrow(new IllegalStateException("fallo simulado al auditar"))
			.when(auditoria)
			.insertar(argThat(evento -> "ORDEN_CREADA".equals(evento.accion())));

		assertThatThrownBy(() -> crearOrdenBasica())
			.isInstanceOf(IllegalStateException.class);

		// Sin orden huérfana, sin evento y sin folio consumido.
		assertThat(contarOrdenes()).isEqualTo(ordenesGuardadas);
		assertThat(auditoria.contar("ORDEN", "ORDEN_CREADA", null, null, null)).isEqualTo(creadas);
		assertThat(ultimoNumeroDeFolio(2026)).isEqualTo(secuencia);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(21)
	void losRolesDeOrdenesSeValidanEnElServicio() {
		String folio = crearOrdenBasica();

		assertThatThrownBy(() -> ordenes.porFolio(folio, soporte()))
			.isInstanceOf(AccesoDenegadoException.class);
		assertThatThrownBy(
				() -> ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, soporte()))
			.isInstanceOf(AccesoDenegadoException.class);

		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
		assertThat(ordenes.porFolio(folio, administrador()).estado())
			.isEqualTo(EstadoOrden.RECIBIDA);
	}

	@Test
	@Order(22)
	void crearConDomicilioCobraUnaVezYGuardaElSnapshot() {
		long conDomicilio = clientes.crear("Cliente con Domicilio", "5554443333",
				"Calle Sintética #10", "", false, operador());
		Servicio lavado = servicio("LAVADO");

		String folio = ordenes.crear(conDomicilio,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
						6200, 2, "Lavado 6.2 kg")),
				null, null, 5000L, operador());

		Orden orden = ordenes.porFolio(folio, operador());
		//5 km → $81.00; total = subtotal + domicilio (spec §7.1) y el IVA
		// calculado sobre ese total: roundHalfUp(20500 × 16, 116) = 2828.
		assertThat(orden.domicilio().centavos()).isEqualTo(8100);
		assertThat(orden.domicilioMetros()).isEqualTo(5000L);
		assertThat(orden.total().centavos()).isEqualTo(20500);
		assertThat(orden.iva().centavos()).isEqualTo(2828);

		// El snapshot guarda km, parámetros y desglose para siempre (ADR-055).
		assertThat(orden.domicilioDetalle()).contains("\"metros_ida\":5000")
			.contains("\"costo_centavos\":8100")
			.contains("\"precio_litro_centavos\":2400")
			.contains("\"factor_viaje\":4")
			.contains("\"minimo_aplicado\":false");
		// Una sola vez por orden: el cargo vive en la orden, no en las líneas.
		assertThat(orden.items()).hasSize(1);
	}

	@Test
	@Order(23)
	void unClienteSinDireccionOtelefonoNoPuedeRecibirDomicilio() {
		Servicio lavado = servicio("LAVADO");
		LineaSolicitada linea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado 6.2 kg");

		// El cliente de prueba no tiene dirección: rechazo claro y sin folio.
		long ordenesAntes = contarOrdenes();
		assertThatThrownBy(() -> ordenes.crear(clienteId, List.of(linea), null, null, 5000L,
				operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("dirección y teléfono");
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);

		// Con dirección pero sin teléfono, tampoco: el teléfono lo limpia
		// esta prueba por SQL porque el alta lo exige como obligatorio.
		long sinTelefono = clientes.crear("Cliente Sin Teléfono", "5550001112",
				"Calle Uno #1", "", false, operador());
		jdbc.sql("UPDATE cliente SET telefono = '', telefono_normalizado = '' WHERE id = :id")
			.param("id", sinTelefono)
			.update();
		assertThatThrownBy(() -> ordenes.crear(sinTelefono, List.of(linea), null, null, 5000L,
				operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("dirección y teléfono");
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
	}

	@Test
	@Order(24)
	void elSnapshotDelDomicilioNoCambiaSiSubeLaGasolina() {
		long conDomicilio = clientes.crear("Cliente Estable", "5555551212",
				"Calle Dos #2", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		LineaSolicitada linea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado 6.2 kg");

		String vieja = ordenes.crear(conDomicilio, List.of(linea), null, null, 5000L,
				operador());
		assertThat(ordenes.porFolio(vieja, operador()).domicilio().centavos()).isEqualTo(8100);

		// Sube la gasolina: la orden nueva cobra con el parámetro nuevo.
		domicilio.setPrecioLitroCentavos(2600);
		try {
			String nueva = ordenes.crear(conDomicilio, List.of(linea), null, null, 5000L,
					operador());
			assertThat(ordenes.porFolio(nueva, operador()).domicilio().centavos())
				.isEqualTo(8800);

			// …y la vieja conserva su snapshot con el precio con el que se
			// calculó: la subida no reescribe órdenes históricas.
			Orden historica = ordenes.porFolio(vieja, operador());
			assertThat(historica.domicilio().centavos()).isEqualTo(8100);
			assertThat(historica.domicilioDetalle())
				.contains("\"precio_litro_centavos\":2400");
		}
		finally {
			domicilio.setPrecioLitroCentavos(2400);
		}
	}

	@Test
	@Order(25)
	void editarPuedeQuitarYRestablecerElDomicilio() {
		long conDomicilio = clientes.crear("Cliente Que Cambia", "5556667788",
				"Calle Tres #3", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		LineaSolicitada linea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado 6.2 kg");

		String folio = ordenes.crear(conDomicilio, List.of(linea), null, null, 5000L,
				operador());

		// El cliente recoge en el local: quitar el domicilio baja el total.
		Orden sinDomicilio = ordenes.editar(folio, List.of(linea), null, operador());
		assertThat(sinDomicilio.domicilio().centavos()).isZero();
		assertThat(sinDomicilio.domicilioMetros()).isNull();
		assertThat(sinDomicilio.domicilioDetalle()).isNull();
		assertThat(sinDomicilio.total().centavos()).isEqualTo(12400);

		// Vuelve la entrega con otros km:3 km → $49.00 (ceil a peso).
		Orden conOtra = ordenes.editar(folio, List.of(linea), 3000L, operador());
		assertThat(conOtra.domicilio().centavos()).isEqualTo(4900);
		assertThat(conOtra.domicilioMetros()).isEqualTo(3000L);
		assertThat(conOtra.total().centavos()).isEqualTo(17300);
	}

	@Test
	@Order(26)
	void previsualizarIncluyeElDomicilioComoElGuardado() {
		Servicio lavado = servicio("LAVADO");
		List<LineaSolicitada> lineas = List.of(new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado 6.2 kg"));

		// Paridad: lo que muestra la vista previa es lo que guarda el alta.
		assertThat(ordenes.previsualizar(lineas).total().centavos()).isEqualTo(12400);
		assertThat(ordenes.previsualizar(lineas, 5000L).total().centavos()).isEqualTo(20500);
		assertThat(ordenes.previsualizar(lineas, 5000L).domicilio().centavos())
			.isEqualTo(8100);
	}

	@Test
	@Order(27)
	void laTintoreriaNoBloqueaNiRetieneTicketsYElAdminCorrigeElMonto() {
		Servicio tintoreria = servicio("TINTORERIA");
		String folio = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1, "Traje de lana",
						null, 15000)),
				null, null, operador());

		// Sin bloqueo de autorización (ADR-055): no queda pendiente…
		assertThat(ordenes.costuraPendiente(ordenes.porFolio(folio, operador()))).isFalse();
		// …las tres copias se encolaron y salieron impresas…
		assertThat(contarTrabajos(folio)).isEqualTo(3);
		// …y la orden avanza sin trabas.
		Orden enProceso = ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null,
				operador());
		assertThat(enProceso.estado()).isEqualTo(EstadoOrden.EN_PROCESO);

		// El administrador corrige el monto en edición (cambiar el monto de
		// una variable es solo suyo, ADR-056); la orden sigue en RECIBIDA
		// porque la cola de §10 solo opera ahí.
		String corregible = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1, "Traje de lana",
						null, 15000)),
				null, null, operador());
		Orden corregida = ordenes.editar(corregible,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1, "Traje de lana",
						null, 12000)),
				administrador());
		assertThat(corregida.items().get(0).precioUnitario().centavos()).isEqualTo(12000);
		assertThat(corregida.total().centavos()).isEqualTo(12000);

		// El operador, en cambio, no puede cambiar ese mismo monto.
		assertThatThrownBy(() -> ordenes.editar(corregible,
				List.of(new LineaSolicitada(tintoreria.id(), null, 1, 0, 1, "Traje de lana",
						null, 13000)),
				operador()))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("cambiar el monto");
	}

	@Test
	@Order(28)
	void elSecadoPendienteAvanzaAProcesoPeroNoAListaHastaPesarlo() {
		Servicio lavado = servicio("LAVADO");
		Servicio secado = servicio("SECADO");
		String folio = ordenes.crear(clienteId,
				List.of(
						new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
								2, "Lavado de 6.2 kg"),
						new LineaSolicitada(secado.id(), variante(secado, "Normal").id(), 1, 0, 1,
								"Secado (por pesar en seco)", null, 0, true)),
				null, null, operador());

		// El secado no aporta importe: el total es solo el lavado y la línea
		// queda con su precio unitario del catálogo, esperando la báscula.
		Orden creada = ordenes.porFolio(folio, operador());
		assertThat(creada.total().centavos()).isEqualTo(12400);
		OrdenItem pendiente = item(creada, 2);
		assertThat(pendiente.descripcion()).isEqualTo("Secado (por pesar en seco)");
		assertThat(pendiente.subtotal().centavos()).isZero();
		assertThat(pendiente.peso().gramos()).isZero();
		assertThat(pendiente.pesoFacturable().gramos()).isZero();
		assertThat(pendiente.precioUnitario().centavos()).isEqualTo(1500);

		// Tampoco bloquea las tickets: las tres copias salieron impresas.
		assertThat(contarTrabajos(folio)).isEqualTo(3);

		// No bloquea el paso a EN_PROCESO…
		Orden enProceso = ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null,
				operador());
		assertThat(enProceso.estado()).isEqualTo(EstadoOrden.EN_PROCESO);

		// …pero sí el paso a LISTA hasta capturar los kilos.
		assertThatThrownBy(() -> ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null,
				operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("Hay un secado por pesar en seco");

		// Se capturan los kilos en la edición: la línea pasa a cálculo normal
		// y cobra el mínimo de $75.00 (ADR-056).
		Orden editada = ordenes.editar(folio,
				List.of(
						new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
								2, "Lavado de 6.2 kg"),
						new LineaSolicitada(secado.id(), variante(secado, "Normal").id(), 1, 4000,
								1, "Secado 4 kg", null, 0, false)),
				operador());
		assertThat(editada.folio()).isEqualTo(folio);
		assertThat(editada.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(editada.total().centavos()).isEqualTo(12400 + 7500);
		OrdenItem pesada = item(editada, 2);
		assertThat(pesada.peso().gramos()).isEqualTo(4000);
		assertThat(pesada.subtotal().centavos()).isEqualTo(7500);

		// Con los kilos capturados, la orden sí pasa a LISTA.
		Orden lista = ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		assertThat(lista.estado()).isEqualTo(EstadoOrden.LISTA);
	}

	@Test
	@Order(29)
	void elDomicilioSoloEntregaCobraLaMitadDelViajeYGuardaElModo() {
		long conDomicilio = clientes.crear("Cliente Solo Entrega", "5553210099",
				"Calle Cuatro #4", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		LineaSolicitada linea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado de 6.2 kg");

		//5 km completos (factor4): $81.00.
		String completo = ordenes.crear(conDomicilio, List.of(linea), null, null, 5000L,
				ModoDomicilio.COMPLETO, operador());
		Orden ordenCompleta = ordenes.porFolio(completo, operador());
		assertThat(ordenCompleta.domicilio().centavos()).isEqualTo(8100);
		assertThat(ordenCompleta.domicilioDetalle()).contains("\"modo\":\"COMPLETO\"")
			.contains("\"factor_viaje\":4");

		//5 km solo entrega (factor2): viaje10 km → $40.50 → ceil $41.00.
		String solo = ordenes.crear(conDomicilio, List.of(linea), null, null, 5000L,
				ModoDomicilio.SOLO_ENTREGA, operador());
		Orden ordenSolo = ordenes.porFolio(solo, operador());
		assertThat(ordenSolo.domicilio().centavos()).isEqualTo(4100);
		assertThat(ordenSolo.total().centavos()).isEqualTo(12400 + 4100);
		assertThat(ordenSolo.domicilioDetalle()).contains("\"modo\":\"SOLO_ENTREGA\"")
			.contains("\"factor_viaje\":2")
			.contains("\"viaje_metros\":10000");
	}

	@Test
	@Order(30)
	void sePuedeAgregarYQuitarElDomicilioEditandoEnProceso() {
		long conDomicilio = clientes.crear("Cliente en Proceso", "5557770011",
				"Calle Cinco #5", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		LineaSolicitada linea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado de 6.2 kg");
		String folio = ordenes.crear(conDomicilio, List.of(linea), null, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());

		// Agregar la entrega en proceso, en modo solo-entrega (ADR-056).
		Orden conEnvio = ordenes.editar(folio, List.of(linea), 5000L,
				ModoDomicilio.SOLO_ENTREGA, operador());
		assertThat(conEnvio.folio()).isEqualTo(folio);
		assertThat(conEnvio.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(conEnvio.domicilio().centavos()).isEqualTo(4100);
		assertThat(conEnvio.total().centavos()).isEqualTo(12400 + 4100);
		assertThat(conEnvio.domicilioDetalle()).contains("\"modo\":\"SOLO_ENTREGA\"");

		// Quitarlo también: el total vuelve a ser solo el de las líneas.
		Orden sinEnvio = ordenes.editar(folio, List.of(linea), null, null, operador());
		assertThat(sinEnvio.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(sinEnvio.domicilio().centavos()).isZero();
		assertThat(sinEnvio.domicilioMetros()).isNull();
		assertThat(sinEnvio.total().centavos()).isEqualTo(12400);
	}

	@Test
	@Order(31)
	void elTicketDelSecadoPendienteYElDomicilioSoloEntregaLleganAlDocumento() {
		long conDomicilio = clientes.crear("Cliente Ticket Pendiente", "5558880022",
				"Calle Seis #6", "", false, operador());
		Servicio lavado = servicio("LAVADO");
		Servicio secado = servicio("SECADO");
		LineaSolicitada lavadoLinea = new LineaSolicitada(lavado.id(),
				variante(lavado, "Normal").id(), 1, 6200, 2, "Lavado de 6.2 kg");
		LineaSolicitada secadoPendiente = new LineaSolicitada(secado.id(),
				variante(secado, "Normal").id(), 1, 0, 1, "Secado (por pesar en seco)", null, 0,
				true);
		String folio = ordenes.crear(conDomicilio,
				List.of(lavadoLinea, secadoPendiente), null, null, 5000L,
				ModoDomicilio.SOLO_ENTREGA, operador());

		// El documento lleva la línea «Por pesar» y el cargo de solo entrega.
		TicketDoc doc = tickets.documentoPorFolio(folio);
		assertThat(doc.lineas()).hasSize(2);
		TicketDoc.Linea pendiente = doc.lineas().get(1);
		assertThat(pendiente.descripcion()).isEqualTo("Secado (por pesar en seco)");
		assertThat(pendiente.cantidad()).isEqualTo("Por pesar");
		assertThat(pendiente.subtotal()).isEqualTo("Por pesar");
		assertThat(doc.domicilioCentavos()).isEqualTo(4100);
		assertThat(doc.total()).isEqualTo("$165.00");

		// Al capturar los kilos, la reimpresión muestra el costo real.
		LineaSolicitada secadoPesado = new LineaSolicitada(secado.id(),
				variante(secado, "Normal").id(), 1, 4000, 1, "Secado 4 kg", null, 0, false);
		ordenes.editar(folio, List.of(lavadoLinea, secadoPesado), 5000L,
				ModoDomicilio.SOLO_ENTREGA, operador());

		TicketDoc pesado = tickets.documentoPorFolio(folio);
		assertThat(pesado.lineas().get(1).descripcion()).isEqualTo("Secado 4 kg");
		assertThat(pesado.lineas().get(1).cantidad()).isEqualTo("4 kg");
		assertThat(pesado.lineas().get(1).subtotal()).isEqualTo("$75.00");
		assertThat(pesado.total()).isEqualTo("$240.00");
	}

	@Test
	@Order(32)
	void laEntregaHoyExigeLavadoExpressYNoConsumeFolio() {
		Servicio lavado = servicio("LAVADO");
		Servicio express = servicio("EXPRESS");
		LocalDate hoy = LocalDate.parse("2026-06-15");
		long ordenesAntes = contarOrdenes();
		int foliosAntes = ultimoNumeroDeFolio(2026);

		// Sin express: la regla del servidor rechaza ANTES de consumir folio.
		assertThatThrownBy(() -> ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
						6200, 2, "Lavado de 6.2 kg")),
				hoy, null, operador()))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining(
					"La entrega hoy solo aplica si la orden incluye lavado express");
		assertThat(contarOrdenes()).isEqualTo(ordenesAntes);
		assertThat(ultimoNumeroDeFolio(2026)).isEqualTo(foliosAntes);

		// Con express (kilos > 0): se guarda con la fecha de hoy.
		String conExpress = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(express.id(), variante(express, "Normal").id(), 1,
						6200, 1, "Lavado express 6.2 kg")),
				hoy, null, operador());
		assertThat(ordenes.porFolio(conExpress, operador()).fechaEntregaEstimada())
			.isEqualTo(hoy);
		assertThat(ultimoNumeroDeFolio(2026)).isEqualTo(foliosAntes + 1);

		// Una fecha distinta de hoy no necesita express (regla existente).
		String otroDia = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
						6200, 2, "Lavado de 6.2 kg")),
				LocalDate.parse("2026-06-20"), null, operador());
		assertThat(ordenes.porFolio(otroDia, operador()).fechaEntregaEstimada())
			.isEqualTo(LocalDate.parse("2026-06-20"));
	}

	// ------------------------------------------------------------- apoyo

	private String crearOrdenBasica() {
		Servicio lavado = servicio("LAVADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
						2, "Lavado 6.2 kg")),
				null, "", operador());
	}

	private String crearConCostura() {
		Servicio costura = servicio("COSTURA");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Costura de falda", null,
						15000)),
				null, null, operador());
	}

	private String crearConDescripcion(String descripcion) {
		Servicio lavado = servicio("LAVADO");
		return ordenes.crear(clienteId,
				List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1, 6200,
						2, descripcion)),
				null, null, operador());
	}

	private static OrdenItem item(Orden orden, int linea) {
		return orden.items().stream()
			.filter(item -> item.linea() == linea)
			.findFirst()
			.orElseThrow();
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

	private static long numero(String folio) {
		return Long.parseLong(folio.substring(folio.length() - 6));
	}

	private long contarOrdenes() {
		return jdbc.sql("SELECT COUNT(*) FROM orden").query(Long.class).single();
	}

	/** Simula el flujo de autorización de §10 escribiendo {@code autorizado_por}. */
	private void autorizarCostura(String folio, Long usuario) {
		jdbc.sql("""
				UPDATE orden_item SET autorizado_por = :usuario
				WHERE orden_id = (SELECT id FROM orden WHERE folio = :folio)
				""")
			.param("usuario", usuario)
			.param("folio", folio)
			.update();
	}

	/** El último número asignado a un año de la secuencia de folios (§8). */
	private int ultimoNumeroDeFolio(int anio) {
		return jdbc.sql("SELECT ultimo_numero FROM secuencia_folio WHERE anio = :anio")
			.param("anio", anio)
			.query(Integer.class)
			.optional()
			.orElse(0);
	}

	/** Trabajos de impresión de una orden (spec §11.4). */
	private long contarTrabajos(String folio) {
		return jdbc.sql("""
				SELECT COUNT(*) FROM ticket_impresion t
				JOIN orden o ON o.id = t.orden_id
				WHERE o.folio = :folio
				""")
			.param("folio", folio)
			.query(Long.class)
			.single();
	}

	private Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

	private Usuario operador() {
		return usuarios.porId(operadorId).orElseThrow();
	}

	private Usuario soporte() {
		return usuarios.porId(soporteId).orElseThrow();
	}

}
