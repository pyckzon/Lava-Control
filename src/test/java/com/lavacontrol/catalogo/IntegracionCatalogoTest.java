package com.lavacontrol.catalogo;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

/**
 * Integración del catálogo contra SQLite en archivo (nunca {@code :memory:}):
 * el catálogo sembrado por {@code V2} solo ofrece lo vendible, {@code V4} deja
 * el domicilio inactivo, un alta sin precio queda en borrador y no se puede
 * activar, y cada cambio deja la cadena de auditoría íntegra (ADR-046).
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionCatalogoTest {

	private static final String CLAVE = "clave-segura-12";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private CatalogoService catalogo;

	@Autowired
	private TramoService tramosServicio;

	@Autowired
	private JdbcClient jdbc;

	/**
	 * Espía sobre el repositorio real: sirve para simular la carrera que el
	 * alta tolera (otra sesión toma el código entre la comprobación y el
	 * inserto) sin dejar de pasar por JDBC y por la transacción de verdad.
	 */
	@MockitoSpyBean
	private JdbcCatalogoRepository repositorio;

	/** Espía del repositorio de tramos para forzar un fallo a mitad de escritura. */
	@MockitoSpyBean
	private JdbcTramoRepository tramoRepositorio;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private UsuarioService usuariosServicio;

	@Autowired
	private AuditoriaRepository auditoria;

	@Autowired
	private AuditoriaService cadena;

	private long adminId;

	@BeforeEach
	void preparar() {
		if (usuarios.contarTodos() == 0) {
			adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR, adminId);
		}
		else {
			adminId = usuarios.porUsername("duenio").orElseThrow().id();
		}
	}

	@Test
	@Order(1)
	void elCatalogoSembradoSoloOfreceLoVendible() {
		assertThat(catalogo.todos()).extracting(Servicio::codigo)
			.contains("LAVADO", "SECADO", "COSTURA", "DOMICILIO", "TINTORERIA");

		assertThat(catalogo.vendibles()).allSatisfy(servicio ->
			assertThat(servicio.vendible()).isTrue());
		// V9 (ADR-055): el domicilio se reactivó con su calculadora y la
		// tintorería entra como precio variable vendible.
		assertThat(catalogo.vendibles()).extracting(Servicio::codigo)
			.contains("LAVADO", "EXPRESS", "SECADO", "EDREDON", "COSTURA", "DOMICILIO",
					"TINTORERIA");

		assertThat(catalogo.todos()).filteredOn(s -> s.codigo().equals("DOMICILIO"))
			.singleElement()
			.satisfies(domicilio -> {
				assertThat(domicilio.activo()).isTrue();
				assertThat(domicilio.estado()).isEqualTo("Activo");
				assertThat(domicilio.tipo()).isEqualTo(TipoCalculo.DOMICILIO_KM);
			});
	}

	@Test
	@Order(2)
	void unAltaSinPrecioQuedaEnBorradorYNoSeActiva() {
		long id = catalogo.crear(new AltaServicio("Tintorería", "POR_PIEZA", "0", "0",
				"", "", ""), administrador());

		Servicio borrador = catalogo.porId(id).orElseThrow();
		assertThat(borrador.estado()).isEqualTo("Borrador");
		// La fila nueva (sin precio) no entra a vendibles; la tintorería
		// sembrada por V9 es otra fila y sí es vendible (ADR-055).
		assertThat(catalogo.vendibles()).extracting(Servicio::id).doesNotContain(id);

		assertThatThrownBy(() -> catalogo.activar(id, administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("precio"));

		assertThat(catalogo.porId(id).orElseThrow().estado()).isEqualTo("Borrador");
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(3)
	void agregarLaVarianteLoVuelveVendibleYSeAudita() {
		long id = catalogo.crear(new AltaServicio("Sastrería", "POR_PIEZA", "0", "0",
				"", "", ""), administrador());
		catalogo.agregarVariante(id, "Ajuste de ruedo", "12000", "", administrador());

		assertThat(catalogo.porId(id).orElseThrow().estado()).isEqualTo("Activo");
		assertThat(catalogo.vendibles()).extracting(Servicio::codigo).contains("SASTRERIA");

		assertThat(auditoria.contar("SERVICIO", "SERVICIO_CREADO", null, null, null))
			.isGreaterThanOrEqualTo(2);
		assertThat(auditoria.contar("VARIANTE", "VARIANTE_CREADA", null, null, null)).isOne();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(4)
	void cambiarUnPrecioAuditaElAntesYElDespues() {
		Servicio lavado = catalogo.todos().stream()
			.filter(s -> s.codigo().equals("LAVADO"))
			.findFirst()
			.orElseThrow();
		VarianteServicio normal = lavado.variantes().stream()
			.filter(v -> v.nombre().equals("Normal"))
			.findFirst()
			.orElseThrow();

		catalogo.editarVariante(normal.id(), "Normal", "2100", "", administrador());

		assertThat(auditoria.contar("VARIANTE", "PRECIO_CAMBIADO", null, null, null)).isOne();
		assertThat(cadena.verificarCadena()).isEmpty();

		// Se restituye para no dejar el catálogo de prueba alterado.
		catalogo.editarVariante(normal.id(), "Normal", "2000", "", administrador());
	}

	@Test
	@Order(5)
	void desactivarUnServicioLoRetiraDeLaVentaSinBorrarNada() {
		Servicio tenis = catalogo.todos().stream()
			.filter(s -> s.codigo().equals("TENIS"))
			.findFirst()
			.orElseThrow();

		catalogo.desactivar(tenis.id(), administrador());

		assertThat(catalogo.porId(tenis.id())).isPresent();
		assertThat(catalogo.porId(tenis.id()).orElseThrow().activo()).isFalse();
		assertThat(catalogo.vendibles()).extracting(Servicio::codigo).doesNotContain("TENIS");
		assertThat(auditoria.contar("SERVICIO", "SERVICIO_DESACTIVADO", null, null, null))
			.isOne();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(6)
	void siElCodigoSeTomaEntreLaComprobacionYElInsertoSeReintentaConSufijo() {
		long antes = auditoria.contar("SERVICIO", "SERVICIO_CREADO", null, null, null);
		// Primera llamada: el código ya lo tomó otra sesión (UNIQUE). Después,
		// el repositorio real: el reintento debe insertar y no dejar rastro del
		// intento fallido.
		doThrow(new DuplicateKeyException("UNIQUE constraint failed: servicio.codigo"))
			.doCallRealMethod()
			.when(repositorio)
			.insertarServicio(anyString(), anyString(), any(TipoCalculo.class), anyLong(),
					anyLong(), anyBoolean(), anyBoolean(), anyInt());

		long id = catalogo.crear(new AltaServicio("Mantas", "POR_PIEZA", "0", "0",
				"", "", ""), administrador());

		Servicio creado = catalogo.porId(id).orElseThrow();
		assertThat(creado.codigo()).isEqualTo("MANTAS_2");
		assertThat(catalogo.todos()).filteredOn(s -> s.nombre().equals("Mantas")).hasSize(1);
		assertThat(auditoria.contar("SERVICIO", "SERVICIO_CREADO", null, null, null))
			.isEqualTo(antes + 1);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(7)
	void elPlanchadoTraeSuTablaDeTramosYSeVendeAunqueSusVariantesNoTenganPrecio() {
		Servicio planchado = porCodigo("PLANCHADO");

		assertThat(planchado.tramos()).hasSize(12);
		assertThat(planchado.tramos()).extracting(Tramo::desde)
			.containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
		assertThat(planchado.tramos()).extracting(Tramo::precioTotalCentavos)
			.containsExactly(1500L, 3000L, 4500L, 6000L, 7500L, 7000L,
					8500L, 10000L, 11500L, 12000L, 13500L, 12000L);
		assertThat(planchado.tramos()).allSatisfy(t -> {
			assertThat(t.desde()).isEqualTo(t.hasta());
			assertThat(t.activo()).isTrue();
		});

		// Normal y Grande solo cuentan unidades; su precio propio es cero.
		assertThat(planchado.variantes()).filteredOn(v -> v.nombre().equals("Normal"))
			.singleElement()
			.satisfies(v -> {
				assertThat(v.precioCentavos()).isZero();
				assertThat(v.unidadesTramo()).isOne();
			});
		assertThat(planchado.variantes()).filteredOn(v -> v.nombre().equals("Grande"))
			.singleElement()
			.satisfies(v -> {
				assertThat(v.precioCentavos()).isZero();
				// Una prenda Grande cuenta como dos unidades del tramo.
				assertThat(v.unidadesTramo()).isEqualTo(2);
			});

		assertThat(planchado.cobrable()).isTrue();
		assertThat(planchado.estado()).isEqualTo("Activo");
		assertThat(catalogo.vendibles()).extracting(Servicio::codigo)
			.contains("PLANCHADO", "PLANCHADO_ESPECIAL");

		// El especial es un servicio aparte: no tiene tramos.
		assertThat(porCodigo("PLANCHADO_ESPECIAL").tramos()).isEmpty();
	}

	@Test
	@Order(8)
	void guardarLaTablaDeTramosPersisteYDejaLaCadenaDeAuditoriaIntegra() {
		Servicio planchado = porCodigo("PLANCHADO");
		long antes = auditoria.contar("SERVICIO", "SERVICIO_TRAMOS_ACTUALIZADOS", null, null, null);
		List<String> precios = preciosV7();
		precios.set(0, "1600");

		tramosServicio.guardar(planchado.id(), precios, administrador());

		assertThat(catalogo.porId(planchado.id()).orElseThrow().tramos())
			.filteredOn(t -> t.desde() == 1)
			.singleElement()
			.satisfies(t -> assertThat(t.precioTotalCentavos()).isEqualTo(1600));
		assertThat(auditoria.contar("SERVICIO", "SERVICIO_TRAMOS_ACTUALIZADOS", null, null, null))
			.isEqualTo(antes + 1);
		assertThat(cadena.verificarCadena()).isEmpty();

		// Se restituye la tabla de la spec para no alterar el resto de pruebas.
		precios.set(0, "1500");
		tramosServicio.guardar(planchado.id(), precios, administrador());
	}

	@Test
	@Order(9)
	void unaTablaIncompletaNoEscribeNadaNiRompeLaCadena() {
		Servicio planchado = porCodigo("PLANCHADO");
		List<String> incompleta = new ArrayList<>(preciosV7());
		incompleta.remove(11);

		assertThatThrownBy(() -> tramosServicio.guardar(planchado.id(), incompleta,
				administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("tramos"));

		assertThat(catalogo.porId(planchado.id()).orElseThrow().tramos()).hasSize(12);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(10)
	void guardarLosTramosInsertaElQueFaltaYDesactivaElQueSobra() {
		long id = porCodigo("PLANCHADO").id();

		// Tabla desviada a mano: falta el tramo de 5 y sobra uno de 13.
		jdbc.sql("DELETE FROM servicio_tramo WHERE servicio_id = :servicio AND desde = 5")
			.param("servicio", id)
			.update();
		long sobrante = jdbc.sql("""
				INSERT INTO servicio_tramo
					(servicio_id, desde, hasta, precio_total_centavos, activo, orden)
				VALUES (:servicio, 13, 13, 9999, 1, 13)
				RETURNING id
				""")
			.param("servicio", id)
			.query(Long.class)
			.single();

		tramosServicio.guardar(id, preciosV7(), administrador());

		List<Tramo> tabla = catalogo.porId(id).orElseThrow().tramos();
		assertThat(tabla).filteredOn(t -> t.desde() == 5).singleElement()
			.satisfies(t -> {
				assertThat(t.activo()).isTrue();
				assertThat(t.precioTotalCentavos()).isEqualTo(7500);
			});
		// Lo que queda fuera de la tabla no se borra: se desactiva.
		assertThat(tabla).filteredOn(t -> t.desde() == 13).singleElement()
			.satisfies(t -> {
				assertThat(t.activo()).isFalse();
				assertThat(t.precioTotalCentavos()).isEqualTo(9999);
			});
		assertThat(cadena.verificarCadena()).isEmpty();

		// Se retira la fila que el propio guardado dejó inactiva.
		jdbc.sql("DELETE FROM servicio_tramo WHERE id = :id")
			.param("id", sobrante)
			.update();
	}

	@Test
	@Order(11)
	void guardarNormalizaUnTramoViejoConRangoMultiUnidad() {
		long id = porCodigo("PLANCHADO").id();
		// Fila manipulada: cubre toda la tabla. Sin normalizar, su precio se
		// aplicaría a todas las unidades al calcular la orden.
		jdbc.sql("""
				UPDATE servicio_tramo SET hasta = 12
				WHERE servicio_id = :servicio AND desde = 1
				""")
			.param("servicio", id)
			.update();

		tramosServicio.guardar(id, preciosV7(), administrador());

		List<Tramo> tabla = catalogo.porId(id).orElseThrow().tramos();
		assertThat(tabla).hasSize(12);
		assertThat(tabla).allSatisfy(t -> {
			assertThat(t.desde()).isEqualTo(t.hasta());
			assertThat(t.orden()).isEqualTo(t.desde());
		});
		assertThat(CalculadoraTramo.subtotal(5, tabla.stream().filter(Tramo::activo).toList()))
			.isEqualTo(7500);
	}

	@Test
	@Order(12)
	void siFallaAEscribirLaTablaNoQuedaNadaNiEventoNuevo() {
		long id = porCodigo("PLANCHADO").id();
		long eventos = auditoria.contar("SERVICIO", "SERVICIO_TRAMOS_ACTUALIZADOS", null, null,
				null);
		List<String> precios = preciosV7();
		precios.set(0, "1600");
		precios.set(2, "5000");

		// La primera actualización (tramo 1) se aplica de verdad; la segunda
		// (tramo 3) revienta. La transacción debe deshacer también la primera.
		doCallRealMethod()
			.doThrow(new IllegalStateException("fallo simulado"))
			.when(tramoRepositorio)
			.actualizar(anyLong(), anyInt(), anyInt(), anyLong(), anyInt());

		assertThatThrownBy(() -> tramosServicio.guardar(id, precios, administrador()))
			.isInstanceOf(IllegalStateException.class);

		List<Tramo> tabla = catalogo.porId(id).orElseThrow().tramos();
		assertThat(tabla).filteredOn(t -> t.desde() == 1).singleElement()
			.satisfies(t -> assertThat(t.precioTotalCentavos()).isEqualTo(1500));
		assertThat(tabla).filteredOn(t -> t.desde() == 3).singleElement()
			.satisfies(t -> assertThat(t.precioTotalCentavos()).isEqualTo(4500));
		assertThat(auditoria.contar("SERVICIO", "SERVICIO_TRAMOS_ACTUALIZADOS", null, null,
				null)).isEqualTo(eventos);
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	private Servicio porCodigo(String codigo) {
		return catalogo.todos().stream()
			.filter(s -> s.codigo().equals(codigo))
			.findFirst()
			.orElseThrow();
	}

	/** La tabla de la spec §5.6, como texto capturado por el formulario. */
	private static List<String> preciosV7() {
		return new ArrayList<>(List.of("1500", "3000", "4500", "6000", "7500", "7000",
				"8500", "10000", "11500", "12000", "13500", "12000"));
	}

	private com.lavacontrol.identity.Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

}