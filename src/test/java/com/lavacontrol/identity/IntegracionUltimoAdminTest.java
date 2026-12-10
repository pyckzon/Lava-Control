package com.lavacontrol.identity;

import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.ConflictoException;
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
 * Spec §12: la regla del último administrador activo, ejecutada contra la
 * base SQLite real (no con un repositorio falso): dentro de la transacción se
 * cuenta a los administradores activos vigentes y el conflicto responde 409.
 *
 * <p>Los métodos están en orden porque comparten un único archivo.</p>
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionUltimoAdminTest {

	private static final String CLAVE = "clave-segura-12";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private UsuarioService servicio;

	@Autowired
	private UsuarioRepository repositorio;

	private long adminId() {
		return repositorio.porUsername("duenio").orElseThrow().id();
	}

	@Test
	@Order(1)
	void desactivarAlUltimoAdministradorRespondeConflictoEnLaBaseReal() {
		servicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
		long id = adminId();

		assertThatThrownBy(() -> servicio.desactivar(id, id))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("último administrador");

		assertThat(repositorio.porId(id))
			.hasValueSatisfying(u -> assertThat(u.activo()).isTrue());
		assertThat(repositorio.contarAdministradoresActivos()).isEqualTo(1);
	}

	@Test
	@Order(2)
	void cambiarElRolAlUltimoAdministradorRespondeConflictoEnLaBaseReal() {
		long id = adminId();

		assertThatThrownBy(() -> servicio.cambiarRol(id, Rol.OPERADOR, id))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("último administrador");

		assertThat(repositorio.porId(id))
			.hasValueSatisfying(u -> assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR));
	}

	@Test
	@Order(3)
	void conUnSegundoAdministradorElPrimeroSiSePuedeDesactivar() {
		long primero = adminId();
		long segundo = servicio.crear("encargado", CLAVE, CLAVE, "Encargado",
				Rol.ADMINISTRADOR, primero);

		servicio.desactivar(segundo, primero);

		assertThat(repositorio.porId(segundo))
			.hasValueSatisfying(u -> assertThat(u.activo()).isFalse());
		assertThat(repositorio.contarAdministradoresActivos()).isEqualTo(1);
		assertThat(repositorio.porId(primero))
			.hasValueSatisfying(u -> assertThat(u.activo()).isTrue());
	}

}
