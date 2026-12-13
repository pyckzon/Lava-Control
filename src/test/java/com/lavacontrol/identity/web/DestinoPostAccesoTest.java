package com.lavacontrol.identity.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * ADR-054: tras el login, Soporte aterriza en {@code /soporte} (el Panel no
 * está autorizado para su rol) y Operador y Administrador conservan el
 * destino anterior, {@code /}.
 */
class DestinoPostAccesoTest {

	@Test
	void soporteSeRedirigeASuPantalla() throws Exception {
		MockHttpServletResponse respuesta = new MockHttpServletResponse();

		new DestinoPostAcceso().onAuthenticationSuccess(peticionConContexto(""),
				respuesta, conRol("ROLE_SOPORTE"));

		assertThat(respuesta.getRedirectedUrl()).isEqualTo("/soporte");
	}

	@Test
	void operadorSeRedirigeAlPanel() throws Exception {
		MockHttpServletResponse respuesta = new MockHttpServletResponse();

		new DestinoPostAcceso().onAuthenticationSuccess(peticionConContexto(""),
				respuesta, conRol("ROLE_OPERADOR"));

		assertThat(respuesta.getRedirectedUrl()).isEqualTo("/");
	}

	@Test
	void administradorSeRedirigeAlPanel() throws Exception {
		MockHttpServletResponse respuesta = new MockHttpServletResponse();

		new DestinoPostAcceso().onAuthenticationSuccess(peticionConContexto(""),
				respuesta, conRol("ROLE_ADMINISTRADOR"));

		assertThat(respuesta.getRedirectedUrl()).isEqualTo("/");
	}

	@Test
	void elDestinoDeSoporteConservaElContextoDeLaAplicacion() throws Exception {
		MockHttpServletResponse respuesta = new MockHttpServletResponse();

		new DestinoPostAcceso().onAuthenticationSuccess(peticionConContexto("/lava"),
				respuesta, conRol("ROLE_SOPORTE"));

		assertThat(respuesta.getRedirectedUrl()).isEqualTo("/lava/soporte");
	}

	@Test
	void sinAutenticacionNoSeLanzaErrorYNoSeRedirigeASoporte() throws Exception {
		MockHttpServletResponse respuesta = new MockHttpServletResponse();

		new DestinoPostAcceso().onAuthenticationSuccess(peticionConContexto(""), respuesta,
				null);

		// Sin autoridades se sigue el destino por defecto (/), nunca /soporte.
		assertThat(respuesta.getRedirectedUrl()).isEqualTo("/");
	}

	private static MockHttpServletRequest peticionConContexto(String contexto) {
		MockHttpServletRequest peticion = new MockHttpServletRequest();
		peticion.setContextPath(contexto);
		return peticion;
	}

	private static Authentication conRol(String autoridad) {
		return new UsernamePasswordAuthenticationToken("usuario", "sin-importar",
				List.of(new SimpleGrantedAuthority(autoridad)));
	}

}
