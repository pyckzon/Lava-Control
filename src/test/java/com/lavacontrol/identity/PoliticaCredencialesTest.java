package com.lavacontrol.identity;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spec §6 y ADR-054: username de 3 a 32 caracteres en {@code [a-z0-9._-]},
 * contraseña distinta del username, nombre obligatorio y confirmación
 * coincidente. La longitud mínima depende del rol destino: 8 para
 * Administrador y 5 para Operador y Soporte. Cada regla se prueba en su caso
 * normal, en su límite y en su caso inválido.
 */
class PoliticaCredencialesTest {

	// ----------------------------------------------------------- username

	@Test
	void usernameValidoNoProduceErrores() {
		Map<String, String> errores = PoliticaCredenciales.validar("operadora.uno",
				"contrasena-segura", "contrasena-segura", "Ana López", Rol.OPERADOR);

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

	// --------------------------------------- longitud mínima por rol (ADR-054)

	@Test
	void passwordDeOchoCaracteresEsElLimiteValidoDeAdministrador() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(8), "duenio",
				Rol.ADMINISTRADOR)).isEmpty();
	}

	@Test
	void passwordDeSieteCaracteresSeRechazaParaAdministrador() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(7), "duenio",
				Rol.ADMINISTRADOR))
			.hasValue("La contraseña debe tener al menos 8 caracteres.");
	}

	@Test
	void passwordDeCincoCaracteresEsElLimiteValidoDeOperador() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(5), "operadora.uno",
				Rol.OPERADOR)).isEmpty();
	}

	@Test
	void passwordDeCuatroCaracteresSeRechazaParaOperador() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(4), "operadora.uno",
				Rol.OPERADOR))
			.hasValue("La contraseña debe tener al menos 5 caracteres.");
	}

	@Test
	void passwordDeCincoCaracteresEsElLimiteValidoDeSoporte() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(5), "soporte.uno",
				Rol.SOPORTE)).isEmpty();
	}

	@Test
	void passwordDeCuatroCaracteresSeRechazaParaSoporte() {
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(4), "soporte.uno",
				Rol.SOPORTE))
			.hasValue("La contraseña debe tener al menos 5 caracteres.");
	}

	@Test
	void passwordDeCincoCaracteresSeRechazaParaAdministrador() {
		// Límite cruzado: lo que basta para Operador no basta para Admin.
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(5), "duenio",
				Rol.ADMINISTRADOR)).isPresent();
	}

	@Test
	void passwordDeOchoCaracteresSeAceptaParaOperador() {
		// Límite cruzado: el mínimo del administrador también sirve al operador.
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(8), "operadora.uno",
				Rol.OPERADOR)).isEmpty();
	}

	@Test
	void sinRolSeAplicaElMinimoMasEstricto() {
		// Un rol inválido (null) nunca debilita la regla: pide 8.
		assertThat(PoliticaCredenciales.longitudMinima(null)).isEqualTo(8);
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(7), "duenio", null))
			.hasValue("La contraseña debe tener al menos 8 caracteres.");
		assertThat(PoliticaCredenciales.errorPassword("a".repeat(8), "duenio", null)).isEmpty();
	}

	@Test
	void longitudMinimaSegunElRol() {
		assertThat(PoliticaCredenciales.longitudMinima(Rol.ADMINISTRADOR)).isEqualTo(8);
		assertThat(PoliticaCredenciales.longitudMinima(Rol.OPERADOR)).isEqualTo(5);
		assertThat(PoliticaCredenciales.longitudMinima(Rol.SOPORTE)).isEqualTo(5);
	}

	// ---------------------------------------------------------- contraseña

	@Test
	void passwordIgualAlUsernameSeRechazaParaAdministrador() {
		assertThat(PoliticaCredenciales.errorPassword("administrador", "administrador",
				Rol.ADMINISTRADOR))
			.hasValue("La contraseña debe ser distinta del usuario.");
	}

	@Test
	void passwordIgualAlUsernameSeRechazaParaOperador() {
		assertThat(PoliticaCredenciales.errorPassword("operadora.uno", "operadora.uno",
				Rol.OPERADOR))
			.hasValue("La contraseña debe ser distinta del usuario.");
	}

	@Test
	void passwordVacioSeRechazaComoObligatorio() {
		assertThat(PoliticaCredenciales.errorPassword("", "operadora.uno", Rol.OPERADOR))
			.hasValue("Este campo es obligatorio.");
		assertThat(PoliticaCredenciales.errorPassword(null, "operadora.uno", Rol.OPERADOR))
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
				"lavanderia-2026", "lavanderia-2026", "Beto Hernández", Rol.OPERADOR);

		assertThat(errores).isEmpty();
	}

	@Test
	void credencialesDeAdministradorEnSuLimiteNoProducenErrores() {
		Map<String, String> errores = PoliticaCredenciales.validar("duenio", "clave8ab",
				"clave8ab", "Dueño", Rol.ADMINISTRADOR);

		assertThat(errores).isEmpty();
	}

	@Test
	void todosLosErroresSeDevuelvenEnElOrdenDeValidacion() {
		Map<String, String> errores = PoliticaCredenciales.validar("", "corta", "distinta", "",
				Rol.ADMINISTRADOR);

		assertThat(errores.keySet())
			.containsExactly("username", "password", "confirmacion", "nombre");
	}

	@Test
	void mapaDeErroresVacioCuandoSoloFaltaLaConfirmacion() {
		Map<String, String> errores = PoliticaCredenciales.validar("operadora.uno",
				"contrasena-segura", "otra-cosa", "Ana", Rol.OPERADOR);

		assertThat(errores).containsOnlyKeys("confirmacion");
	}

}
