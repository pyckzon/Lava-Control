package com.lavacontrol.identity;

import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spec §12: {@code username} sin distinguir mayúsculas. Se comprueba en la
 * base real: el lookup usa el {@code COLLATE NOCASE} de la columna y la
 * restricción UNIQUE tampoco distingue mayúsculas.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IntegracionUsernameTest {

	private static final Instant AHORA = Instant.parse("2026-12-08T09:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private UsuarioRepository repositorio;

	@Autowired
	private UsuarioService servicio;

	private long idOperadora;

	@BeforeEach
	void preparar() {
		// La base es un archivo que persiste entre métodos: solo se inserta
		// una vez y después se recupera el id.
		idOperadora = repositorio.porUsername("operadora.uno")
			.map(Usuario::id)
			.orElseGet(() -> repositorio.insertar("operadora.uno", "hash-1", "Ana",
					Rol.OPERADOR, true, AHORA));
	}

	@Test
	void elUsernameSeGuardaTalComoSeEscribio() {
		assertThat(repositorio.porId(idOperadora)).hasValueSatisfying(
				u -> assertThat(u.username()).isEqualTo("operadora.uno"));
	}

	@Test
	void elLookupPorUsernameNoDistingueMayusculas() {
		assertThat(repositorio.porUsername("OPERADORA.UNO"))
			.hasValueSatisfying(u -> assertThat(u.id()).isEqualTo(idOperadora));
		assertThat(repositorio.porUsername("OpErAdOrA.UnO"))
			.hasValueSatisfying(u -> assertThat(u.id()).isEqualTo(idOperadora));
		assertThat(repositorio.porUsername("operadora.uno"))
			.hasValueSatisfying(u -> assertThat(u.id()).isEqualTo(idOperadora));
	}

	@Test
	void laRestriccionUniquenoAdmiteElMismoUsernameEnOtraCasing() {
		assertThatThrownBy(() -> repositorio.insertar("OPERADORA.UNO", "hash-2", "Otra",
				Rol.OPERADOR, true, AHORA))
			.isInstanceOf(DuplicateKeyException.class);

		assertThat(repositorio.contarTodos()).isEqualTo(1);
	}

	@Test
	void elServicioRechazaUnUsernameConMayusculasAntesDeConsultarLaBase() {
		// Spec §6: la política solo admite [a-z0-9._-], así que con "Ana"
		// (mayúscula inicial) el servicio ni siquiera llega a la comprobación
		// de duplicado.
		assertThatThrownBy(() -> servicio.crear("Ana", "clave-segura-12",
				"clave-segura-12", "Otra Ana", Rol.OPERADOR, idOperadora))
			.isInstanceOf(ValidacionException.class);

		assertThat(repositorio.contarTodos()).isEqualTo(1);
		// El lookup NOCASE sigue encontrando al usuario con cualquier casing.
		assertThat(repositorio.porUsername("OPERADORA.UNO"))
			.hasValueSatisfying(u -> assertThat(u.id()).isEqualTo(idOperadora));
	}

	@Test
	void elUsernameDelSistemaSigueSiendoUnicoEnLaBase() {
		assertThat(repositorio.todos())
			.extracting(Usuario::username)
			.doesNotHaveDuplicates();
	}

}
