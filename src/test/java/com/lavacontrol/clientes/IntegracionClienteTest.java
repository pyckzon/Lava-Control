package com.lavacontrol.clientes;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integración de clientes contra SQLite en archivo (ADR-047): la búsqueda sin
 * acentos funciona con la columna de {@code V5}, el teléfono duplicado se
 * detecta y admite confirmación, la baja lógica saca al cliente de la búsqueda
 * y la auditoría conserva la cadena íntegra.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionClienteTest {

	private static final String CLAVE = "clave-segura-12";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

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

	private long adminId;
	private long operadorId;

	@BeforeEach
	void preparar() {
		if (usuarios.contarTodos() == 0) {
			adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			operadorId = usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana",
					Rol.OPERADOR, adminId);
		}
		else {
			adminId = usuarios.porUsername("duenio").orElseThrow().id();
			operadorId = usuarios.porUsername("operadora.uno").orElseThrow().id();
		}
	}

	@Test
	@Order(1)
	void elOperadorCreaYEncuentraAlClienteSinAcentos() {
		long id = clientes.crear("María Fernández", "555 123 4567", "Calle 1 #2", "",
				false, operador());

		assertThat(clientes.buscar("maria")).extracting(Cliente::nombre)
			.contains("María Fernández");
		assertThat(clientes.buscar("MARIA FERNANDEZ")).extracting(Cliente::id).contains(id);
		assertThat(clientes.buscar("1234567")).extracting(Cliente::id).contains(id);
		assertThat(clientes.buscar("zzz")).isEmpty();
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_CREADO", null, null, null)).isOne();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(2)
	void elTelefonoDuplicadoSeAvisaYSePuedeConfirmar() {
		long primero = clientes.crear("Pedro Ruiz", "555 987 6543", "", "", false, operador());

		assertThatThrownBy(() -> clientes.crear("Otra Persona", "555 987 6543", "", "", false,
				operador()))
			.isInstanceOf(TelefonoDuplicadoException.class)
			.satisfies(e -> assertThat(((TelefonoDuplicadoException) e).coincidencias())
				.extracting(Cliente::id).contains(primero));

		long segundo = clientes.crear("José Ruiz", "555 987 6543", "", "", true, operador());
		assertThat(clientes.porId(segundo).id()).isEqualTo(segundo);
		assertThat(clientes.coincidencias("5559876543")).hasSize(2);
	}

	@Test
	@Order(3)
	void editarActualizaLaBusquedaYAuditaElAntesYElDespues() {
		long id = clientes.crear("Ana López", "555 111 2222", "", "", false, operador());

		clientes.editar(id, "Ana López de Ruiz", "555 333 4444", "Calle 5 #5", "",
				false, operador());

		assertThat(clientes.buscar("lopez de ruiz")).extracting(Cliente::id).contains(id);
		assertThat(clientes.buscar("3334444")).extracting(Cliente::id).contains(id);
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_EDITADO", null, null, null)).isOne();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(4)
	void desactivarLoRetiraDeLaBusquedaSinBorrarlo() {
		long id = clientes.crear("Cliente Temporal", "555 777 8888", "", "", false, operador());

		clientes.desactivar(id, administrador());

		assertThat(clientes.buscar("temporal")).isEmpty();
		assertThat(clientes.porId(id).activo()).isFalse();
		assertThat(auditoria.contar("CLIENTE", "CLIENTE_DESACTIVADO", null, null, null)).isOne();
		assertThat(cadena.verificarCadena()).isEmpty();
	}

	@Test
	@Order(5)
	void buscarConComodinesDeLikeNoDevuelveNadaEnSQLite() {
		// El orden 1 dejó un "María Fernández" activo: con `LIKE` sin escapar,
		// un `%` habría devuelto todo el listado (ADR-048).
		assertThat(clientes.buscar("%")).isEmpty();
		assertThat(clientes.buscar("_")).isEmpty();
		assertThat(clientes.buscar("%%")).isEmpty();
		assertThat(clientes.buscar("maria")).extracting(Cliente::nombre)
			.contains("María Fernández");
	}

	@Test
	@Order(6)
	void laBarraInvertidaSeBuscaComoTextoYNoComoEscape() {
		clientes.crear("María Barra", "555 111 0001", "", "", false, operador());

		assertThat(clientes.buscar("\\")).isEmpty();
		assertThat(clientes.buscar("mar\\ia")).isEmpty();
		assertThat(clientes.buscar("maria")).extracting(Cliente::nombre)
			.contains("María Barra");
	}

	@Test
	@Order(7)
	void elBuscadorDevuelveComoMaximoVeinteResultados() {
		for (int i = 1; i <= 25; i++) {
			clientes.crear("Comun Cliente " + i, "555 900 " + String.format("%04d", i),
					"", "", false, operador());
		}

		assertThat(clientes.buscar("comun")).hasSize(20);
	}

	private Usuario administrador() {
		return usuarios.porId(adminId).orElseThrow();
	}

	private Usuario operador() {
		return usuarios.porId(operadorId).orElseThrow();
	}

}
