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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.file.Path;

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

	/**
	 * Espía sobre el repositorio real: sirve para simular la carrera que el
	 * alta tolera (otra sesión toma el código entre la comprobación y el
	 * inserto) sin dejar de pasar por JDBC y por la transacción de verdad.
	 */
	@MockitoSpyBean
	private JdbcCatalogoRepository repositorio;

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
			.contains("LAVADO", "SECADO", "COSTURA", "DOMICILIO");

		assertThat(catalogo.vendibles()).allSatisfy(servicio ->
			assertThat(servicio.vendible()).isTrue());
		assertThat(catalogo.vendibles()).extracting(Servicio::codigo)
			.contains("LAVADO", "EXPRESS", "SECADO", "EDREDON", "COSTURA")
			.doesNotContain("DOMICILIO");

		assertThat(catalogo.todos()).filteredOn(s -> s.codigo().equals("DOMICILIO"))
			.singleElement()
			.satisfies(domicilio -> {
				assertThat(domicilio.activo()).isFalse();
				assertThat(domicilio.estado()).isEqualTo("Inactivo");
			});
	}

	@Test
	@Order(2)
	void unAltaSinPrecioQuedaEnBorradorYNoSeActiva() {
		long id = catalogo.crear(new AltaServicio("Tintorería", "POR_PIEZA", "0", "0",
				"", "", ""), administrador());

		Servicio borrador = catalogo.porId(id).orElseThrow();
		assertThat(borrador.estado()).isEqualTo("Borrador");
		assertThat(catalogo.vendibles()).extracting(Servicio::codigo)
			.doesNotContain("TINTORERIA");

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

	private com.lavacontrol.identity.Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

}