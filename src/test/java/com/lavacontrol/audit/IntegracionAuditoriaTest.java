package com.lavacontrol.audit;

import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spec §13 sobre SQLite real: la cadena de hash se verifica contra la base,
 * la tabla rechaza UPDATE y DELETE por trigger, y el filtro por actor
 * aprovecha el {@code COLLATE NOCASE} de {@code usuario.username}.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IntegracionAuditoriaTest {

	private static final Instant AHORA = Instant.parse("2026-12-08T09:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private AuditoriaRepository repositorio;

	@Autowired
	private AuditoriaService servicio;

	@Autowired
	private UsuarioService usuarios;

	@Autowired
	private UsuarioRepository usuariosRepositorio;

	@Autowired
	private JdbcClient jdbc;

	private long adminId;
	private long operadorId;
	private int eventosBase;

	@BeforeEach
	void preparar() {
		if (repositorio.contar(null, null, null, null, null) > 0) {
			// Los métodos siguientes comparten la misma base en archivo.
			adminId = usuariosRepositorio.porUsername("duenio").orElseThrow().id();
			operadorId = usuariosRepositorio.porUsername("operadora.uno").orElseThrow().id();
			eventosBase = (int) repositorio.contar(null, null, null, null, null);
			return;
		}

		// El servicio ya audita el alta (SETUP_ADMIN y USUARIO_CREADO).
		adminId = usuarios.crearPrimerAdmin("duenio", "clave-segura-12", "clave-segura-12",
				"Dueño");
		operadorId = usuarios.crear("operadora.uno", "clave-segura-12", "clave-segura-12",
				"Ana", Rol.OPERADOR, adminId);

		servicio.registrar("USUARIO", "999", "LOGIN_FALLO", null, null,
				Map.of("username", "noexiste"));
		servicio.registrar("USUARIO", String.valueOf(operadorId), "PASSWORD_RESET", operadorId,
				null, null);

		eventosBase = 4;
	}

	@Test
	void laCadenaDeLaBaseRealSeVerificaSinRupturas() {
		assertThat(repositorio.todasPorOrdenDeId()).hasSize(eventosBase);
		assertThat(servicio.verificarCadena()).isEmpty();
	}

	@Test
	void elPrimerEventoDeLaBaseParteDeSesentaCeros() {
		EventoAuditoria primero = repositorio.todasPorOrdenDeId().get(0);

		assertThat(primero.hashAnterior()).isEqualTo("0".repeat(64));
		assertThat(primero.actorId()).isEqualTo(adminId);
	}

	@Test
	void elEventoSinActorSeGuardaConActorNulo() {
		List<EventoAuditoria> sinActor = repositorio.todasPorOrdenDeId().stream()
			.filter(e -> e.actorId() == null)
			.toList();

		assertThat(sinActor).hasSize(1);
		assertThat(sinActor.get(0).accion()).isEqualTo("LOGIN_FALLO");
		assertThat(sinActor.get(0).despues()).isEqualTo("{\"username\":\"noexiste\"}");
	}

	@Test
	void laTablaRechazaUpdate() {
		assertThatThrownBy(() -> jdbc.sql(
				"UPDATE evento_auditoria SET accion = 'FORJADO' WHERE id = 1").update())
			.hasMessageContaining("append-only");

		assertThat(repositorio.todasPorOrdenDeId().get(0).accion()).isEqualTo("SETUP_ADMIN");
	}

	@Test
	void laTablaRechazaDelete() {
		assertThatThrownBy(() -> jdbc.sql("DELETE FROM evento_auditoria WHERE id = 1").update())
			.hasMessageContaining("append-only");

		assertThat(repositorio.todasPorOrdenDeId()).hasSize(eventosBase);
	}

	@Test
	void elFiltroPorActorNoDistingueMayusculas() {
		assertThat(repositorio.contar(null, null, "OpErAdOrA.UnO", null, null)).isEqualTo(1);
		assertThat(repositorio.contar(null, null, "operadora.uno", null, null)).isEqualTo(1);
		assertThat(repositorio.contar(null, null, "duenio", null, null)).isEqualTo(2);
		assertThat(repositorio.buscar(null, null, "OPERADORA.UNO", null, null, 10, 0))
			.singleElement()
			.satisfies(fila -> assertThat(fila.evento().accion()).isEqualTo("PASSWORD_RESET"));
	}

	@Test
	void elFiltroPorAccionYEntidadAcutaSobreLaBase() {
		assertThat(repositorio.contar("USUARIO", "LOGIN_FALLO", null, null, null)).isEqualTo(1);
		assertThat(repositorio.contar("ORDEN", null, null, null, null)).isZero();
	}

}
