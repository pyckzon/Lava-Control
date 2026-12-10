package com.lavacontrol.identity;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spec §6: username de 3 a 32 caracteres en {@code [a-z0-9._-]}, contraseña de
 * al menos 12 caracteres distinta del username, nombre obligatorio y
 * confirmación coincidente. Cada regla se prueba en su caso normal, en su
 * límite y en su caso inválido.
 */
class PoliticaCredencialesTest {

	// ----------------------------------------------------------- username

	@Test
	void usernameValidoNoProduceErrores() {
		Map<String, String> errores = PoliticaCredenciales.validar("operadora.uno",
				"contrasena-segura", "contrasena-segura", "Ana López");

		assertThat(errores).isEmpty();
	}

	@Test
	void usernameDeTresCaracteresEsElLimiteInferiorValido() {
		assertThat(PoliticaCredenciales.errorUsername("abc")).isEmpty();
	}

	@Test
	void usernameDeDosCaracteresSeRechaza() {
		assertThat(PoliticaCredenciales.errorUsername("ab")).isPresent();
	}

	@Test
	void usernameDeTreintaYDosCaracteresEsElLimiteSuperiorValido() {
		assertThat(PoliticaCredenciales.errorUsername("a".repeat(32))).isEmpty();
	}

	@Test
	void usernameDeTreintaYTresCaracteresSeRechaza() {
		assertThat(PoliticaCredenciales.errorUsername("a".repeat(33))).isPresent();
	}

	@Test
	void usernameConMayusculasSeRechaza() {
		assertThat(PoliticaCredenciales.errorUsername("Ana")).isPresent();
	}

	@Test
	void usernameConCaracteresFueraDelConjuntoSeRechaza() {
		assertThat(PoliticaCredenciales.errorUsername("en elia")).isPresent();
		assertThat(PoliticaCredenciales.errorUsername("ñorita")).isPresent();
		assertThat(PoliticaCredenciales.errorUsername("admin@lava")).isPresent();
	}

	@Test
	void usernameConCaracteresPermitidosSeAcepta() {
		assertThat(PoliticaCredenciales.errorUsername("a.b_c-d9")).isEmpty();
	}

	@Test
	void usernameVacioSeRechazaComoObligatorio() {
		assertThat(PoliticaCredenciales.errorUsername("")).hasValue("Este campo es obligatorio.");
		assertThat(PoliticaCredenciales.errorUsername("   "))
			.hasValue("Este campo es obligatorio.");
	}

	@Test
	void usernameNuloSeRechazaComoObligatorio() {
		assertThat(PoliticaCredenciales.errorUsername(null))
			.hasValue("Este campo es obligatorio.");
	}

	// ---------------------------------------------------------- contraseña

	@Test
	void passwordDeDoceCaracteresEsElLimiteValido() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(12), "operadora.uno")).isEmpty();
	}

	@Test
	void passwordDeOnceCaracteresSeRechaza() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(11), "operadora.uno"))
			.hasValue("La contraseña debe tener al menos 12 caracteres.");
	}

	@Test
	void passwordIgualAlUsernameSeRechaza() {
		assertThat(PoliticaCredenciales.errorPassword("administrador1", "administrador1"))
			.hasValue("La contraseña debe ser distinta del usuario.");
	}

	@Test
	void passwordVacioSeRechazaComoObligatorio() {
		assertThat(PoliticaCredenciales.errorPassword("", "operadora.uno"))
			.hasValue("Este campo es obligatorio.");
		assertThat(PoliticaCredenciales.errorPassword(null, "operadora.uno"))
			.hasValue("Este campo es obligatorio.");
	}

	// -------------------------------------------------------- confirmación

	@Test
	void confirmacionDistintaSeRechaza() {
		assertThat(PoliticaCredenciales.errorConfirmacion("contrasena-segura", "otra-contrasena"))
			.hasValue("Las contraseñas no coinciden.");
	}

	@Test
	void confirmacionIgualSeAcepta() {
		assertThat(PoliticaCredenciales.errorConfirmacion("contrasena-segura",
				"contrasena-segura")).isEmpty();
	}

	@Test
	void sinPasswordNiConfirmacionNoSeAgregaElErrorDeConfirmacion() {
		// Límite: la validación de confirmación solo se dispara si hay dato.
		assertThat(PoliticaCredenciales.errorConfirmacion(null, null)).isEmpty();
	}

	@Test
	void passwordSinConfirmacionSeRechaza() {
		assertThat(PoliticaCredenciales.errorConfirmacion("contrasena-segura", null))
			.hasValue("Las contraseñas no coinciden.");
	}

	// --------------------------------------------------------------- nombre

	@Test
	void nombreObligatorioSeRechazaSiEstaVacio() {
		assertThat(PoliticaCredenciales.errorNombre(null))
			.hasValue("Este campo es obligatorio.");
		assertThat(PoliticaCredenciales.errorNombre("  ")).hasValue("Este campo es obligatorio.");
	}

	@Test
	void nombreConContenidoSeAcepta() {
		assertThat(PoliticaCredenciales.errorNombre("Ana")).isEmpty();
	}

	// ------------------------------------------------------ validación total

	@Test
	void credencialesCompletasValidasNoProducenErrores() {
		Map<String, String> errores = PoliticaCredenciales.validar("operadora.dos",
				"lavanderia-2026", "lavanderia-2026", "Beto Hernández");

		assertThat(errores).isEmpty();
	}

	@Test
	void todosLosErroresSeDevuelvenEnElOrdenDeValidacion() {
		Map<String, String> errores = PoliticaCredenciales.validar("", "corta", "distinta", "");

		assertThat(errores.keySet())
			.containsExactly("username", "password", "confirmacion", "nombre");
	}

	@Test
	void mapaDeErroresVacioCuandoSoloFaltaLaConfirmacion() {
		Map<String, String> errores = PoliticaCredenciales.validar("operadora.uno",
				"contrasena-segura", "otra-cosa", "Ana");

		assertThat(errores).containsOnlyKeys("confirmacion");
	}

}
