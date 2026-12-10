package com.lavacontrol.identity.audit;

import com.lavacontrol.audit.AuditoriaRepositoryFalso;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.UsuarioRepositoryFalso;
import com.lavacontrol.shared.RelojSistema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.userdetails.User;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Spec §13: {@code LOGIN_OK}, {@code LOGIN_FALLO} y {@code LOGOUT} con su
 * contenido exacto, y la regla de que un fallo de auditoría nunca rompe el
 * acceso del usuario.
 */
class EventosAccesoTest {

	private static final Instant AHORA = Instant.parse("2026-12-08T09:12:00Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private UsuarioRepositoryFalso usuarios;
	private AuditoriaRepositoryFalso auditoria;
	private EventosAcceso eventos;

	@BeforeEach
	void preparar() {
		usuarios = new UsuarioRepositoryFalso();
		auditoria = new AuditoriaRepositoryFalso();
		eventos = new EventosAcceso(nuevoServicio(auditoria), usuarios);
		usuarios.insertar("duenio", "hash-secreto", "Dueño", Rol.ADMINISTRADOR, true, AHORA);
		usuarios.insertar("operadora.uno", "hash-secreto", "Ana", Rol.OPERADOR, true, AHORA);
	}

	// ------------------------------------------------------------- LOGIN_OK

	@Test
	void loginCorrectoDejaLoginOkConElIdDelUsuario() {
		eventos.accesoCorrecto(new AuthenticationSuccessEvent(
				autenticado("duenio", "hash-secreto")));

		EventoAuditoria evento = unico("LOGIN_OK");
		assertThat(evento.entidad()).isEqualTo("USUARIO");
		assertThat(evento.entidadId()).isEqualTo("1");
		assertThat(evento.actorId()).isEqualTo(1L);
		assertThat(evento.despues())
			.isEqualTo("{\"rol\":\"ADMINISTRADOR\",\"username\":\"duenio\"}");
	}

	@Test
	void loginOkNuncaIncluyeLaContrasena() {
		eventos.accesoCorrecto(new AuthenticationSuccessEvent(
				autenticado("operadora.uno", "hash-secreto")));

		EventoAuditoria evento = unico("LOGIN_OK");
		assertThat(evento.despues())
			.doesNotContain("hash-secreto")
			.doesNotContain("password")
			.contains("OPERADOR");
	}

	@Test
	void loginOkDeUsuarioQueYaNoExisteNoRegistraNiLanza() {
		assertThatCode(() -> eventos.accesoCorrecto(
				new AuthenticationSuccessEvent(autenticado("fantasma", "x"))))
			.doesNotThrowAnyException();

		assertThat(auditoria.todosEnBase()).isEmpty();
	}

	// ---------------------------------------------------------- LOGIN_FALLO

	@Test
	void loginFallidoDejaLoginFalloSinActor() {
		eventos.accesoFallido(falloDeCredenciales("noexiste", "mala"));

		EventoAuditoria evento = unico("LOGIN_FALLO");
		assertThat(evento.actorId()).isNull();
		assertThat(evento.entidad()).isEqualTo("USUARIO");
		assertThat(evento.entidadId()).isEqualTo("noexiste");
		assertThat(evento.despues()).isEqualTo("{\"username\":\"noexiste\"}");
	}

	@Test
	void loginFallidoNoIncluyeLaContrasenaIntentada() {
		eventos.accesoFallido(falloDeCredenciales("duenio", "clave-secreta"));

		assertThat(unico("LOGIN_FALLO").despues())
			.isEqualTo("{\"username\":\"duenio\"}")
			.doesNotContain("clave-secreta");
	}

	@Test
	void loginFallidoProduceElMismoEventoParaUsuarioInexistenteYExistente() {
		// Ninguno de los dos casos puede distinguirse por el evento: mismo
		// accion, sin actor y solo el username en despues.
		eventos.accesoFallido(falloDeCredenciales("fantasma", "clave"));
		eventos.accesoFallido(falloDeCredenciales("duenio", "clave"));

		assertThat(auditoria.todosEnBase()).hasSize(2);
		EventoAuditoria inexistente = auditoria.todosEnBase().get(0);
		EventoAuditoria existente = auditoria.todosEnBase().get(1);
		assertThat(existente.accion()).isEqualTo(inexistente.accion());
		assertThat(existente.actorId()).isNull();
		assertThat(existente.entidadId()).isEqualTo("duenio");
		assertThat(inexistente.entidadId()).isEqualTo("fantasma");
	}

	// --------------------------------------------------------------- LOGOUT

	@Test
	void logoutDejaLogoutConElIdDelUsuario() {
		eventos.cierreDeSesion(new LogoutSuccessEvent(autenticado("duenio", "hash-secreto")));

		EventoAuditoria evento = unico("LOGOUT");
		assertThat(evento.entidadId()).isEqualTo("1");
		assertThat(evento.actorId()).isEqualTo(1L);
		assertThat(evento.despues()).isNull();
	}

	@Test
	void logoutDeUsuarioQueYaNoExisteNoRegistraNiLanza() {
		assertThatCode(() -> eventos.cierreDeSesion(
				new LogoutSuccessEvent(autenticado("fantasma", "x"))))
			.doesNotThrowAnyException();

		assertThat(auditoria.todosEnBase()).isEmpty();
	}

	// ------------------------------------------- la auditoría no rompe el acceso

	@Test
	void falloDeAuditoriaNoImpideElLoginCorrecto() {
		auditoria.fallarAlInsertar();

		assertThatCode(() -> eventos.accesoCorrecto(
				new AuthenticationSuccessEvent(autenticado("duenio", "hash-secreto"))))
			.doesNotThrowAnyException();
	}

	@Test
	void falloDeAuditoriaNoImpideElLoginFallido() {
		auditoria.fallarAlInsertar();

		assertThatCode(() -> eventos.accesoFallido(falloDeCredenciales("noexiste", "mala")))
			.doesNotThrowAnyException();
	}

	@Test
	void falloDeAuditoriaNoImpideElLogout() {
		auditoria.fallarAlInsertar();

		assertThatCode(() -> eventos.cierreDeSesion(
				new LogoutSuccessEvent(autenticado("duenio", "hash-secreto"))))
			.doesNotThrowAnyException();
	}

	@Test
	void falloDelLookupNoImpideElLoginCorrecto() {
		UsuarioRepositoryFalso roto = new UsuarioRepositoryFalso() {
			@Override
			public java.util.Optional<com.lavacontrol.identity.Usuario> porUsername(
					String username) {
				throw new IllegalStateException("la base de usuarios no responde");
			}
		};
		EventosAcceso conRepositorioRoto = new EventosAcceso(nuevoServicio(auditoria), roto);

		assertThatCode(() -> conRepositorioRoto.accesoCorrecto(
				new AuthenticationSuccessEvent(autenticado("duenio", "hash-secreto"))))
			.doesNotThrowAnyException();
	}

	// --------------------------------------------------------------- auxiliares

	private AuditoriaService nuevoServicio(AuditoriaRepositoryFalso repositorio) {
		return new AuditoriaService(repositorio, new RelojSistema(Clock.fixed(AHORA, ZONA)));
	}

	private static Authentication autenticado(String username, String passwordHash) {
		User principal = new User(username, passwordHash,
				AuthorityUtils.createAuthorityList("ROLE_OPERADOR"));
		return UsernamePasswordAuthenticationToken.authenticated(principal, null,
				principal.getAuthorities());
	}

	private static AuthenticationFailureBadCredentialsEvent falloDeCredenciales(
			String username, String password) {
		Authentication intento = new UsernamePasswordAuthenticationToken(username, password);
		return new AuthenticationFailureBadCredentialsEvent(intento,
				new org.springframework.security.authentication.BadCredentialsException(
						"Usuario o contraseña incorrectos."));
	}

	/** Falla si el evento esperado no es exactamente uno. */
	private EventoAuditoria unico(String accion) {
		java.util.List<EventoAuditoria> encontrados = auditoria.todosEnBase().stream()
			.filter(e -> e.accion().equals(accion))
			.toList();
		assertThat(encontrados).as("eventos %s", accion).hasSize(1);
		return encontrados.get(0);
	}

}
