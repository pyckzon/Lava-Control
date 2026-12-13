package com.lavacontrol.identity;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Reglas de usuarios (spec §6 y §12, ADR-054): validación de credenciales con
 * mínimo según el rol destino, alta del primer administrador atómica, regla del
 * último administrador dentro de la transacción, auditoría de cada cambio e
 * invalidación inmediata de sesiones al resetear contraseña o desactivar.
 */
@Service
public class UsuarioService {

	private static final String ENTIDAD = "USUARIO";

	private final UsuarioRepository usuarios;
	private final AuditoriaService auditoria;
	private final Reloj reloj;
	private final PasswordEncoder codificador;
	private final SessionRegistry sesiones;

	public UsuarioService(UsuarioRepository usuarios, AuditoriaService auditoria, Reloj reloj,
			PasswordEncoder codificador, SessionRegistry sesiones) {
		this.usuarios = Objects.requireNonNull(usuarios, "el repositorio no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
		this.codificador = Objects.requireNonNull(codificador, "el codificador no puede ser nulo");
		this.sesiones = Objects.requireNonNull(sesiones, "el registro de sesiones no puede ser nulo");
	}

	/**
	 * Crea el único primer usuario como ADMINISTRADOR. Solo inserta si la
	 * tabla está vacía: la otra petición de la carrera no crea nada y recibe
	 * {@link ConflictoException} (409).
	 */
	@Transactional
	public long crearPrimerAdmin(String username, String password, String confirmacion,
			String nombre) {
		// El primer usuario es siempre administrador: aplica su mínimo (8, ADR-054).
		exigirCredencialesValidas(username, password, confirmacion, nombre,
				Rol.ADMINISTRADOR);
		return crearPrimerAdminCodificado(username, codificador.encode(password), nombre.trim());
	}

	/**
	 * Inserta el primer administrador con el hash ya calculado, sin volver a
	 * validar ni a codificar. Lo usa {@code ConfiguracionInicialService} para
	 * que el BCrypt (lo más lento de la operación) ocurra <strong>fuera</strong>
	 * de la transacción: si la transacción abriera antes, retendría la única
	 * conexión del pool y la otra petición de la carrera no podría consultar
	 * la tabla, recibiendo 404 en lugar del 409 que corresponde.
	 *
	 * <p>La validación debe haber ocurrido antes de llamar a este método.</p>
	 */
	@Transactional
	public long crearPrimerAdminCodificado(String username, String passwordHash, String nombre) {
		Instant ahora = reloj.ahora();
		Long id = usuarios
			.insertarPrimerAdmin(username, passwordHash, nombre, ahora)
			.orElseThrow(() -> new ConflictoException(
					"El primer administrador ya fue creado; use su usuario para entrar."));

		auditoria.registrar(ENTIDAD, String.valueOf(id), "SETUP_ADMIN", id,
				null, Map.of("username", username, "nombre", nombre,
						"rol", Rol.ADMINISTRADOR.name()));
		return id;
	}

	/** Alta de un usuario por parte de un administrador. */
	@Transactional
	public long crear(String username, String password, String confirmacion, String nombre,
			Rol rol, long actorId) {
		Objects.requireNonNull(rol, "el rol no puede ser nulo");
		exigirCredencialesValidas(username, password, confirmacion, nombre, rol);
		if (usuarios.porUsername(username).isPresent()) {
			throw new ConflictoException("Ya existe un usuario con ese nombre de usuario.");
		}

		Instant ahora = reloj.ahora();
		long id;
		try {
			id = usuarios.insertar(username, codificador.encode(password), nombre.trim(), rol,
					true, ahora);
		}
		catch (DuplicateKeyException e) {
			throw new ConflictoException("Ya existe un usuario con ese nombre de usuario.", e);
		}

		auditoria.registrar(ENTIDAD, String.valueOf(id), "USUARIO_CREADO", actorId,
				null, Map.of("username", username, "nombre", nombre.trim(),
						"rol", rol.name()));
		return id;
	}

	/**
	 * Desactivación lógica. El último administrador activo no se puede
	 * desactivar: la comprobación ocurre dentro de la transacción (spec §12).
	 */
	@Transactional
	public void desactivar(long id, long actorId) {
		Usuario usuario = exigirUsuario(id);
		exigirNoSerUltimoAdministrador(usuario, true);
		Instant ahora = reloj.ahora();

		usuarios.desactivar(id, ahora);
		auditoria.registrar(ENTIDAD, String.valueOf(id), "USUARIO_DESACTIVADO", actorId,
				Map.of("activo", usuario.activo()), Map.of("activo", false));
		expirarSesiones(usuario.username());
	}

	/**
	 * Cambio de rol. Si el cambio quita la calidad de administrador al último
	 * administrador activo, se responde 409.
	 *
	 * <p>El cambio invalida las sesiones del afectado (ADR-043): las
	 * autoridades quedan cacheadas en la sesión, así que sin expirarlas un
	 * administrador degradado conservaría {@code ROLE_ADMINISTRADOR} hasta el
	 * cierre de la sesión (30 minutos) y uno promovido no obtendría el rol
	 * nuevo hasta volver a entrar. El actor puede ser el propio afectado
	 * (autodegradación): la petición en curso termina con normalidad y la
	 * siguiente se cierra, mandando al usuario a {@code /login?expired}.</p>
	 *
	 * <p>Cambiar un usuario al rol que ya tiene no es un evento: no se
	 * actualiza, no se audita y no se cierra ninguna sesión, para no llenar la
	 * cadena con eventos falsos.</p>
	 */
	@Transactional
	public void cambiarRol(long id, Rol nuevoRol, long actorId) {
		Usuario usuario = exigirUsuario(id);
		Objects.requireNonNull(nuevoRol, "el rol no puede ser nulo");
		if (usuario.rol() == nuevoRol) {
			return;
		}
		exigirNoSerUltimoAdministrador(usuario, nuevoRol != Rol.ADMINISTRADOR);
		Instant ahora = reloj.ahora();

		usuarios.actualizarRol(id, nuevoRol, ahora);
		auditoria.registrar(ENTIDAD, String.valueOf(id), "USUARIO_ROL_CAMBIADO", actorId,
				Map.of("rol", usuario.rol().name()), Map.of("rol", nuevoRol.name()));
		expirarSesiones(usuario.username());
	}

	/**
	 * Reset de contraseña. Las sesiones activas del usuario se invalidan de
	 * inmediato, sin esperar los 30 minutos de la sesión (spec §12).
	 */
	@Transactional
	public void resetearPassword(long id, String password, String confirmacion, long actorId) {
		Usuario usuario = exigirUsuario(id);
		// El mínimo es el del rol que el usuario tiene hoy (ADR-054).
		Map<String, String> errores = PoliticaCredenciales.validar(usuario.username(), password,
				confirmacion, usuario.nombre(), usuario.rol());
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}

		Instant ahora = reloj.ahora();
		usuarios.actualizarPassword(id, codificador.encode(password), ahora);
		// Nunca se audita el contenido de una contraseña, ni siquiera hasheada.
		auditoria.registrar(ENTIDAD, String.valueOf(id), "PASSWORD_RESET", actorId, null, null);
		expirarSesiones(usuario.username());
	}

	private void exigirCredencialesValidas(String username, String password, String confirmacion,
			String nombre, Rol rol) {
		Map<String, String> errores = PoliticaCredenciales.validar(username, password, confirmacion,
				nombre, rol);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}
	}

	private Usuario exigirUsuario(long id) {
		return usuarios.porId(id)
			.orElseThrow(() -> new NoEncontradoException("Usuario no encontrado."));
	}

	/**
	 * La regla del último administrador se evalúa dentro de la transacción de
	 * la operación, contra el recuento vigente de administradores activos.
	 */
	private void exigirNoSerUltimoAdministrador(Usuario usuario,
			boolean pierdeCalidadDeAdministrador) {
		if (!usuario.activo() || usuario.rol() != Rol.ADMINISTRADOR
				|| !pierdeCalidadDeAdministrador) {
			return;
		}
		if (usuarios.contarAdministradoresActivos() <= 1) {
			throw new ConflictoException(
					"No se puede desactivar ni cambiar el rol del último administrador activo.");
		}
	}

	/** Marca como vencidas todas las sesiones activas de ese username. */
	private void expirarSesiones(String username) {
		for (Object principal : sesiones.getAllPrincipals()) {
			if (principal instanceof User usuario
					&& usuario.getUsername().equalsIgnoreCase(username)) {
				for (SessionInformation sesion : sesiones.getAllSessions(principal, false)) {
					sesion.expireNow();
				}
			}
		}
	}

}
