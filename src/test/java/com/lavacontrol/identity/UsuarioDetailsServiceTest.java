package com.lavacontrol.identity;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spec §12: los errores de login no revelan si la cuenta existe. Un usuario
 * desactivado produce exactamente la misma excepción y el mismo mensaje que
 * uno inexistente.
 */
class UsuarioDetailsServiceTest {

	private UsuarioRepositoryFalso repositorio;
	private UsuarioDetailsService servicio;

	@BeforeEach
	void preparar() {
		repositorio = new UsuarioRepositoryFalso();
		servicio = new UsuarioDetailsService(repositorio);
		repositorio.insertar("operadora.uno", "hash-1", "Ana", Rol.OPERADOR, true,
				java.time.Instant.parse("2026-12-08T09:00:00Z"));
		repositorio.insertar("retirada", "hash-2", "Retirada", Rol.OPERADOR, false,
				java.time.Instant.parse("2026-12-08T09:00:00Z"));
	}

	@Test
	void usuarioActivoSeCargaConSuRol() {
		User detalles = (User) servicio.loadUserByUsername("operadora.uno");

		assertThat(detalles.getUsername()).isEqualTo("operadora.uno");
		assertThat(detalles.getAuthorities())
			.extracting("authority")
			.containsExactly("ROLE_OPERADOR");
	}

	@Test
	void usuarioDesactivadoProduceElMismoErrorQueElInexistente() {
		Throwable desactivado = errorDe("retirada");
		Throwable inexistente = errorDe("noexiste");

		assertThat(desactivado).isInstanceOf(UsernameNotFoundException.class);
		assertThat(desactivado.getMessage())
			.isEqualTo(inexistente.getMessage())
			.isEqualTo(UsuarioDetailsService.MENSAJE_LOGIN_FALLIDO);
	}

	@Test
	void elMensajeDeErrorNoMencionaElUsuarioIntentado() {
		assertThat(errorDe("noexiste").getMessage()).doesNotContain("noexiste");
	}

	private Throwable errorDe(String username) {
		try {
			servicio.loadUserByUsername(username);
		}
		catch (UsernameNotFoundException e) {
			return e;
		}
		throw new AssertionError("se esperaba UsernameNotFoundException para " + username);
	}

}
