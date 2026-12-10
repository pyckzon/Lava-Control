package com.lavacontrol.audit;

import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.util.Map;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spec §13: los triggers solo bloquean UPDATE y DELETE, así que un atacante
 * con acceso directo a la base podría INSERTAR una fila forjada. Esa fila
 * altera la cadena de hash y la verificación la detecta en su id exacto.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IntegracionAuditoriaAlteradaTest {

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private AuditoriaService servicio;

	@Autowired
	private AuditoriaRepository repositorio;

	@Autowired
	private JdbcClient jdbc;

	@Test
	void unaFilaForjadaInsertadaDirectamenteSeDetectaEnLaCadena() {
		servicio.registrar("USUARIO", "1", "SETUP_ADMIN", null, null,
				Map.of("username", "duenio", "rol", "ADMINISTRADOR"));
		servicio.registrar("USUARIO", "1", "LOGIN_OK", null, null,
				Map.of("username", "duenio", "rol", "ADMINISTRADOR"));
		assertThat(servicio.verificarCadena()).isEmpty();

		// INSERT directo: los triggers de append-only no lo impiden.
		jdbc.sql("""
				INSERT INTO evento_auditoria
					(entidad, entidad_id, accion, actor_id, ocurrido_at,
					 antes, despues, hash_anterior, hash_actual)
				VALUES ('USUARIO', '1', 'LOGIN_FALLO', NULL, :ocurrido,
					 NULL, :despues, :hashAnterior, :hashActual)
				""")
			.param("ocurrido", 1765200000000L)
			.param("despues", "{\"username\":\"duenio\",\"rol\":\"OPERADOR\"}")
			.param("hashAnterior", "0".repeat(64))
			.param("hashActual", "f".repeat(64))
			.update();

		OptionalLong roto = servicio.verificarCadena();

		assertThat(roto).isPresent();
		// La primera fila rota es exactamente la forjada (la más reciente).
		var todas = repositorio.todasPorOrdenDeId();
		assertThat(roto.getAsLong()).isEqualTo(todas.get(todas.size() - 1).id());
		// Las dos filas originales siguen íntegras.
		assertThat(todas).hasSize(3);
	}

}
