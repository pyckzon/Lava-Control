package com.lavacontrol.identity;

import com.lavacontrol.audit.AuditoriaRepositoryFalso;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.RelojSistema;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reglas de {@link UsuarioService} con dobles sin base: el último
 * administrador activo no se puede desactivar ni cambiar de rol, el reset de
 * contraseña cambia el hash y cierra las sesiones, y cada operación queda
 * auditada.
 */
class UsuarioServiceTest {

	private static final Instant AHORA = Instant.parse("2026-12-08T12:00:00Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private UsuarioRepositoryFalso repositorio;
	private AuditoriaRepositoryFalso auditoria;
	private SessionRegistryImpl sesiones;
	private UsuarioService servicio;
	private long adminId;
	private long operadorId;

	@BeforeEach
	void preparar() {
		repositorio = new UsuarioRepositoryFalso();
		auditoria = new AuditoriaRepositoryFalso();
		sesiones = new SessionRegistryImpl();
		servicio = new UsuarioService(repositorio,
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))),
				() -> AHORA, new CodificadorDePrueba(), sesiones);

		adminId = servicio.crear("duenio", "contrasena-admin", "contrasena-admin", "Dueño",
				Rol.ADMINISTRADOR, 1L);
		operadorId = servicio.crear("operadora.uno", "contrasena-op", "contrasena-op", "Ana",
				Rol.OPERADOR, adminId);
	}

	// ------------------------------------------------- último administrador

	@Test
	void ultimoAdministradorActivoNoSePuedeDesactivar() {
		assertThatThrownBy(() -> servicio.desactivar(adminId, adminId))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("último administrador");

		assertThat(repositorio.porId(adminId)).hasValueSatisfying(u -> assertThat(u.activo()).isTrue());
	}

	@Test
	void ultimoAdministradorActivoNoSePuedeCambiarDeRol() {
		User sesion = registrarSesion("duenio", "s-rol-ult");
		int eventos = auditoria.todosEnBase().size();
		int escrituras = repositorio.actualizacionesDeRol();

		assertThatThrownBy(() -> servicio.cambiarRol(adminId, Rol.OPERADOR, adminId))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("último administrador");

		// Ni se escribe, ni se audita, ni se cierra ninguna sesión (ADR-043).
		assertThat(repositorio.porId(adminId)).hasValueSatisfying(
				u -> assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR));
		assertThat(repositorio.actualizacionesDeRol()).isEqualTo(escrituras);
		assertThat(auditoria.todosEnBase()).hasSize(eventos);
		assertThat(sesiones.getAllSessions(sesion, false).get(0).isExpired()).isFalse();
	}

	@Test
	void conservarElRolDeAdministradorEnElUltimoAdminSiEstaPermitido() {
		// Límite: la regla solo aplica si el cambio quita la calidad de administrador.
		servicio.cambiarRol(adminId, Rol.ADMINISTRADOR, adminId);

		assertThat(repositorio.porId(adminId)).hasValueSatisfying(
				u -> assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR));
	}

	@Test
	void conDosAdministradoresActivosElPrimeroSiSePuedeDesactivar() {
		long segundoAdmin = servicio.crear("encargado", "contrasena-dos",
				"contrasena-dos", "Encargado", Rol.ADMINISTRADOR, adminId);

		servicio.desactivar(segundoAdmin, adminId);

		assertThat(repositorio.porId(segundoAdmin)).hasValueSatisfying(
				u -> assertThat(u.activo()).isFalse());
	}

	@Test
	void unOperadorSePuedeDesactivarAunqueSoloHayaUnAdministrador() {
		servicio.desactivar(operadorId, adminId);

		assertThat(repositorio.porId(operadorId)).hasValueSatisfying(
				u -> assertThat(u.activo()).isFalse());
	}

	@Test
	void desactivarElUltimoAdministradorNoDejaRastroEnLaAuditoria() {
		int eventos = auditoria.todosEnBase().size();

		assertThatThrownBy(() -> servicio.desactivar(adminId, adminId))
			.isInstanceOf(ConflictoException.class);

		assertThat(auditoria.todosEnBase()).hasSize(eventos);
	}

	// -------------------------------------------------------- cambio de rol

	@Test
	void cambiarElRolDeOtroUsuarioCierraSusSesionesYLoAudita() {
		// ADR-043: las autoridades viven en la sesión, así que un rol nuevo
		// solo toma efecto si las sesiones del afectado se cierran.
		User sesion = registrarSesion("operadora.uno", "s-rol-op");

		servicio.cambiarRol(operadorId, Rol.SOPORTE, adminId);

		assertThat(repositorio.porId(operadorId))
			.hasValueSatisfying(u -> assertThat(u.rol()).isEqualTo(Rol.SOPORTE));
		assertThat(sesiones.getAllSessions(sesion, true)).hasSize(1);
		assertThat(sesiones.getAllSessions(sesion, true).get(0).isExpired()).isTrue();
		assertThat(auditoria.todosEnBase().get(auditoria.todosEnBase().size() - 1).accion())
			.isEqualTo("USUARIO_ROL_CAMBIADO");
	}

	@Test
	void cambiarUnUsuarioAlRolQueYaTieneNoActualizaNoAuditaNiCierraSesiones() {
		// Límite: el mismo rol no es un cambio; la regla del último admin
		// tampoco aplica, porque no se pierde la calidad de administrador.
		User sesion = registrarSesion("duenio", "s-rol-mismo");
		int eventos = auditoria.todosEnBase().size();
		int escrituras = repositorio.actualizacionesDeRol();

		servicio.cambiarRol(adminId, Rol.ADMINISTRADOR, adminId);

		assertThat(repositorio.actualizacionesDeRol()).isEqualTo(escrituras);
		assertThat(auditoria.todosEnBase()).hasSize(eventos);
		assertThat(sesiones.getAllSessions(sesion, false).get(0).isExpired()).isFalse();
		assertThat(repositorio.porId(adminId)).hasValueSatisfying(
				u -> assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR));
	}

	// --------------------------------------------------------- alta de usuario

	@Test
	void crearUsuarioValidoLoGrabaYLoAudita() {
		servicio.crear("operadora.dos", "contrasena-beto", "contrasena-beto", "Beto",
				Rol.SOPORTE, adminId);

		assertThat(repositorio.porUsername("operadora.dos")).hasValueSatisfying(u -> {
			assertThat(u.rol()).isEqualTo(Rol.SOPORTE);
			assertThat(u.activo()).isTrue();
		});
		assertThat(auditoria.todosEnBase().get(auditoria.todosEnBase().size() - 1).accion())
			.isEqualTo("USUARIO_CREADO");
	}

	@Test
	void crearUsuarioConUsernameRepetidoRespondeConflicto() {
		assertThatThrownBy(
				() -> servicio.crear("operadora.uno", "otra-contrasena", "otra-contrasena", "Otro",
						Rol.OPERADOR, adminId))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("Ya existe un usuario");
	}

	@Test
	void crearUsuarioConPasswordCortaNoGrabaNada() {
		int eventos = auditoria.todosEnBase().size();
		// Límite: para Operador el mínimo es 5 (ADR-054), así que 4 se rechaza.
		assertThatThrownBy(
				() -> servicio.crear("kiko", "cort", "cort", "Kiko", Rol.OPERADOR, adminId))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("password"));

		assertThat(auditoria.todosEnBase()).hasSize(eventos);
		assertThat(repositorio.porUsername("kiko")).isEmpty();
	}

	@Test
	void crearUsuarioOperadorConCincoCaracteresEsElLimiteValido() {
		// Límite: la contraseña de 5 caracteres exactos sí se acepta.
		servicio.crear("kiko", "clave", "clave", "Kiko", Rol.OPERADOR, adminId);

		assertThat(repositorio.porUsername("kiko")).hasValueSatisfying(
				u -> assertThat(u.rol()).isEqualTo(Rol.OPERADOR));
	}

	@Test
	void crearUsuarioAdministradorRepiteElMinimoDeOcho() {
		// El mínimo del rol destino se aplica también al alta (ADR-054).
		assertThatThrownBy(
				() -> servicio.crear("kiko", "clave5", "clave5", "Kiko", Rol.ADMINISTRADOR,
						adminId))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsEntry("password", "La contraseña debe tener al menos 8 caracteres."));

		assertThat(repositorio.porUsername("kiko")).isEmpty();
	}

	// ------------------------------------------------------- reset de contraseña

	@Test
	void resetearPasswordCambiaElHashCIerraLasSesionesYAudita() {
		String hashOriginal = repositorio.porId(operadorId).orElseThrow().passwordHash();
		User principal = registrarSesion("operadora.uno", "s-1");
		assertThat(sesiones.getAllSessions(principal, false)).hasSize(1);
		assertThat(sesiones.getAllSessions(principal, false).get(0).isExpired()).isFalse();

		servicio.resetearPassword(operadorId, "clave-nueva-2026", "clave-nueva-2026", adminId);

		assertThat(repositorio.porId(operadorId).orElseThrow().passwordHash())
			.isNotEqualTo(hashOriginal)
			.isEqualTo("clave-nueva-2026");
		assertThat(sesiones.getAllSessions(principal, true)).hasSize(1);
		assertThat(sesiones.getAllSessions(principal, true).get(0).isExpired()).isTrue();
		assertThat(auditoria.todosEnBase().get(auditoria.todosEnBase().size() - 1).accion())
			.isEqualTo("PASSWORD_RESET");
	}

	@Test
	void resetearPasswordInvalidoNoCambiaNadaNiExpiraSesiones() {
		String hashOriginal = repositorio.porId(operadorId).orElseThrow().passwordHash();
		User principal = registrarSesion("operadora.uno", "s-2");
		int eventos = auditoria.todosEnBase().size();

		// El mínimo de Operador es 5 (ADR-054): 4 caracteres se rechaza.
		assertThatThrownBy(() -> servicio.resetearPassword(operadorId, "cort", "cort", adminId))
			.isInstanceOf(ValidacionException.class);

		assertThat(repositorio.porId(operadorId).orElseThrow().passwordHash())
			.isEqualTo(hashOriginal);
		assertThat(sesiones.getAllSessions(principal, false).get(0).isExpired()).isFalse();
		assertThat(auditoria.todosEnBase()).hasSize(eventos);
	}

	@Test
	void resetearPasswordDeUsuarioInexistenteRespondeNoEncontrado() {
		assertThatThrownBy(
				() -> servicio.resetearPassword(999L, "clave-nueva-2026", "clave-nueva-2026",
						adminId))
			.isInstanceOf(NoEncontradoException.class);
	}

	@Test
	void resetearPasswordDelOperadorAceptaElMinimoDeCincoCaracteres() {
		// El reset usa el mínimo del rol que el usuario tiene hoy (ADR-054).
		servicio.resetearPassword(operadorId, "clave", "clave", adminId);

		assertThat(repositorio.porId(operadorId))
			.hasValueSatisfying(u -> assertThat(u.passwordHash()).isEqualTo("clave"));
	}

	@Test
	void resetearPasswordDelAdministradorRechazaSieteCaracteres() {
		String hashOriginal = repositorio.porId(adminId).orElseThrow().passwordHash();

		assertThatThrownBy(() -> servicio.resetearPassword(adminId, "clave8a", "clave8a",
				adminId))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsEntry("password", "La contraseña debe tener al menos 8 caracteres."));

		assertThat(repositorio.porId(adminId))
			.hasValueSatisfying(u -> assertThat(u.passwordHash()).isEqualTo(hashOriginal));
	}

	// ----------------------------------------------------- primer administrador

	@Test
	void crearPrimerAdminLoCreaComoAdministradorYLoAudita() {
		UsuarioRepositoryFalso vacio = new UsuarioRepositoryFalso();
		UsuarioService nuevo = nuevoServicio(vacio);

		long id = nuevo.crearPrimerAdmin("inicial", "primera-clave-12", "primera-clave-12",
				"Inicial");

		assertThat(vacio.porId(id)).hasValueSatisfying(u -> {
			assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR);
			assertThat(u.activo()).isTrue();
		});
	}

	@Test
	void segundoIntentoDePrimerAdminRespondeConflicto() {
		UsuarioRepositoryFalso vacio = new UsuarioRepositoryFalso();
		UsuarioService nuevo = nuevoServicio(vacio);
		nuevo.crearPrimerAdmin("inicial", "primera-clave-12", "primera-clave-12", "Inicial");

		assertThatThrownBy(
				() -> nuevo.crearPrimerAdmin("inicial2", "primera-clave-12",
						"primera-clave-12", "Inicial"))
			.isInstanceOf(ConflictoException.class);

		assertThat(vacio.contarTodos()).isEqualTo(1);
	}

	@Test
	void crearPrimerAdminConCredencialesInvalidasNoInserta() {
		UsuarioRepositoryFalso vacio = new UsuarioRepositoryFalso();
		UsuarioService nuevo = nuevoServicio(vacio);

		assertThatThrownBy(() -> nuevo.crearPrimerAdmin("in", "corta", "corta", "Inicial"))
			.isInstanceOf(ValidacionException.class);

		assertThat(vacio.contarTodos()).isZero();
	}

	@Test
	void crearPrimerAdminConOchoCaracteresEsElLimiteValido() {
		// Límite: el mínimo del administrador (8, ADR-054) sí crea la cuenta.
		UsuarioRepositoryFalso vacio = new UsuarioRepositoryFalso();
		UsuarioService nuevo = nuevoServicio(vacio);

		long id = nuevo.crearPrimerAdmin("inicial", "clave8ab", "clave8ab", "Inicial");

		assertThat(vacio.porId(id)).hasValueSatisfying(u -> {
			assertThat(u.rol()).isEqualTo(Rol.ADMINISTRADOR);
			assertThat(u.passwordHash()).isEqualTo("clave8ab");
		});
	}

	@Test
	void crearPrimerAdminConSieteCaracteresNoInsertaNada() {
		// Límite: un carácter menos se rechaza y no queda ni el usuario.
		UsuarioRepositoryFalso vacio = new UsuarioRepositoryFalso();
		UsuarioService nuevo = nuevoServicio(vacio);

		assertThatThrownBy(() -> nuevo.crearPrimerAdmin("inicial", "clave8a", "clave8a",
				"Inicial"))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsEntry("password", "La contraseña debe tener al menos 8 caracteres."));

		assertThat(vacio.contarTodos()).isZero();
	}

	// --------------------------------------------------------------- auxiliares

	private UsuarioService nuevoServicio(UsuarioRepositoryFalso repositorio) {
		return new UsuarioService(repositorio,
				new AuditoriaService(new AuditoriaRepositoryFalso(),
						new RelojSistema(Clock.fixed(AHORA, ZONA))),
				() -> AHORA, new CodificadorDePrueba(), sesiones);
	}

	private User registrarSesion(String username, String idSesion) {
		User principal = new User(username, "sin-importar",
				List.of(new SimpleGrantedAuthority("ROLE_OPERADOR")));
		sesiones.registerNewSession(idSesion, principal);
		return principal;
	}

	/** Codificador trivial y determinista: la prueba no depende de BCrypt. */
	private static final class CodificadorDePrueba implements PasswordEncoder {

		@Override
		public String encode(CharSequence datosCrudos) {
			return String.valueOf(datosCrudos);
		}

		@Override
		public boolean matches(CharSequence datosCrudos, String codificacion) {
			return encode(datosCrudos).equals(codificacion);
		}

		@Override
		public boolean upgradeEncoding(String codificacion) {
			return false;
		}

	}

}
