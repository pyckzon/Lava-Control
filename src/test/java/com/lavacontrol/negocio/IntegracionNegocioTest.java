package com.lavacontrol.negocio;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.identity.ConfiguracionInicialService;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.ValidacionException;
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

import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integración de {@code negocio} y de la configuración inicial contra SQLite
 * en archivo (nunca {@code :memory:}): la migración V3 aplica sin fila, el
 * upsert mantiene una sola fila, el setup deja un usuario y un negocio, y un
 * bloque inválido no escribe nada (ADR-045).
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionNegocioTest {

	private static final String CLAVE = "clave-segura-12";
	private static final Instant AHORA = Instant.parse("2026-12-08T12:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private NegocioRepository repositorio;

	@Autowired
	private ConfiguracionInicialService configuracion;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private AuditoriaRepository auditoria;

	@Autowired
	private JdbcClient jdbc;

	@Test
	@Order(1)
	void migracionesAplicanSinFilaInicialDeNegocio() {
		assertThat(jdbc.sql("SELECT version FROM flyway_schema_history "
				+ "WHERE success = 1 ORDER BY installed_rank").query(String.class).list())
			.containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");
		assertThat(contarFilas()).isZero();
	}

	@Test
	@Order(2)
	void configurarConBloqueInvalidoNoEscribeNiUsuarioNiNegocio() {
		// Bloque de credenciales inválido (contraseña de 6 caracteres).
		assertThatThrownBy(() -> configuracion.configurar(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", "5550102030", ""),
				"duenio", "corta", "corta", "Dueño"))
			.isInstanceOf(ValidacionException.class);

		// Bloque de negocio inválido (teléfono de 5 caracteres).
		assertThatThrownBy(() -> configuracion.configurar(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", "12345", ""),
				"duenio", CLAVE, CLAVE, "Dueño"))
			.isInstanceOf(ValidacionException.class);

		assertThat(usuarios.contarTodos()).isZero();
		assertThat(contarFilas()).isZero();
		assertThat(auditoria.contar("USUARIO", "SETUP_ADMIN", null, null, null)).isZero();
	}

	@Test
	@Order(3)
	void configurarValidoDejaUnAdministradorYLaFilaDeNegocio() {
		long adminId = configuracion.configurar(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", "5550102030",
						"Tu ropa impecable"),
				"duenio", CLAVE, CLAVE, "Dueño");

		assertThat(usuarios.contarTodos()).isOne();
		assertThat(usuarios.porId(adminId))
			.hasValueSatisfying(u -> assertThat(u.rol().name()).isEqualTo("ADMINISTRADOR"));
		assertThat(repositorio.actual()).contains(new DatosNegocio("Lava Limpia",
				"Calle 1 #2", "5550102030", "Tu ropa impecable"));
		assertThat(contarFilas()).isOne();
		assertThat(auditoria.contar("USUARIO", "SETUP_ADMIN", null, null, null)).isOne();

		// Ya configurado: cualquier otro intento responde 404, no 409.
		assertThatThrownBy(() -> configuracion.configurar(
				new DatosNegocio("Otro", "Calle 9 #9", "5550102030", ""),
				"otro.duenio", CLAVE, CLAVE, "Otro"))
			.isInstanceOf(NoEncontradoException.class);
		assertThat(usuarios.contarTodos()).isOne();
	}

	@Test
	@Order(4)
	void guardarReemplazaLaUnicaFilaSinDuplicarla() {
		repositorio.guardar(
				new DatosNegocio("Lava Nueva", "Calle 2 #3", "5550109999", ""), AHORA);

		assertThat(contarFilas()).isOne();
		assertThat(repositorio.actual()).contains(
				new DatosNegocio("Lava Nueva", "Calle 2 #3", "5550109999", ""));
		assertThat(jdbc.sql("SELECT actualizado_at FROM negocio WHERE id = 1")
			.query(Long.class).single()).isEqualTo(AHORA.toEpochMilli());
	}

	private long contarFilas() {
		return jdbc.sql("SELECT COUNT(*) FROM negocio").query(Long.class).single();
	}

}
