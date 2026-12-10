package com.lavacontrol.identity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Acceso a la tabla {@code usuario}. Los lookups por username aprovechan el
 * {@code COLLATE NOCASE} de la columna: no distinguen mayúsculas.
 */
public interface UsuarioRepository {

	Optional<Usuario> porUsername(String username);

	Optional<Usuario> porId(long id);

	/** Todos los usuarios, activos y no, ordenados para la pantalla de administración. */
	List<Usuario> todos();

	/** Total de usuarios sin importar el estado; gobierna la existencia de {@code /setup}. */
	long contarTodos();

	/** Administradores activos; sustenta la regla del último administrador. */
	long contarAdministradoresActivos();

	/**
	 * Alta atómica del primer administrador: solo inserta si la tabla está
	 * vacía (spec §6). Devuelve el id, o vacío si otra petición ya creó un
	 * usuario (la que pierde la carrera no crea nada).
	 */
	Optional<Long> insertarPrimerAdmin(String username, String passwordHash, String nombre,
			Instant ahora);

	/** Alta de un usuario; devuelve su id. */
	long insertar(String username, String passwordHash, String nombre, Rol rol, boolean activo,
			Instant ahora);

	void actualizarPassword(long id, String passwordHash, Instant ahora);

	void actualizarRol(long id, Rol rol, Instant ahora);

	void desactivar(long id, Instant ahora);

}
