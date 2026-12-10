package com.lavacontrol.identity;

import java.time.Instant;
import java.util.Objects;

/**
 * Usuario del sistema. La contraseña viaja solo como hash BCrypt; nunca se
 * registra en logs ni se expone en pantallas.
 */
public record Usuario(
		long id,
		String username,
		String passwordHash,
		String nombre,
		Rol rol,
		boolean activo,
		Instant creadoAt,
		Instant actualizadoAt) {

	public Usuario {
		if (id < 1) {
			throw new IllegalArgumentException("el id del usuario debe ser positivo");
		}
		Objects.requireNonNull(username, "el username no puede ser nulo");
		Objects.requireNonNull(passwordHash, "el hash de contraseña no puede ser nulo");
		Objects.requireNonNull(nombre, "el nombre no puede ser nulo");
		Objects.requireNonNull(rol, "el rol no puede ser nulo");
		Objects.requireNonNull(creadoAt, "creado_at no puede ser nulo");
		Objects.requireNonNull(actualizadoAt, "actualizado_at no puede ser nulo");
	}

}
