package com.lavacontrol.identity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Política única de credenciales (spec §6): username de 3 a 32 caracteres en
 * {@code [a-z0-9._-]}, contraseña de al menos 12 caracteres distinta del
 * username, nombre obligatorio y confirmación coincidente. La usan el alta del
 * primer administrador, la alta de usuarios y el reset de contraseña: una sola
 * implementación de la regla, sin duplicar lógica.
 */
public final class PoliticaCredenciales {

	private static final Pattern USERNAME = Pattern.compile("^[a-z0-9._-]{3,32}$");

	private static final int LONGITUD_MINIMA_PASSWORD = 12;

	private PoliticaCredenciales() {
	}

	/**
	 * Valida los cuatro campos y devuelve los errores por campo (vacío si todo
	 * está bien). El orden de los errores es el orden de validación.
	 */
	public static Map<String, String> validar(String username, String password,
			String confirmacion, String nombre) {
		LinkedHashMap<String, String> errores = new LinkedHashMap<>();
		errorUsername(username).ifPresent(mensaje -> errores.put("username", mensaje));
		errorPassword(password, username).ifPresent(mensaje -> errores.put("password", mensaje));
		errorConfirmacion(password, confirmacion)
			.ifPresent(mensaje -> errores.put("confirmacion", mensaje));
		errorNombre(nombre).ifPresent(mensaje -> errores.put("nombre", mensaje));
		return errores;
	}

	static Optional<String> errorUsername(String username) {
		if (username == null || username.isBlank()) {
			return Optional.of("Este campo es obligatorio.");
		}
		if (!USERNAME.matcher(username).matches()) {
			return Optional.of("El usuario debe tener de 3 a 32 caracteres y usar solo "
					+ "letras minúsculas, números, punto, guion bajo o guion.");
		}
		return Optional.empty();
	}

	static Optional<String> errorPassword(String password, String username) {
		if (password == null || password.isEmpty()) {
			return Optional.of("Este campo es obligatorio.");
		}
		if (password.length() < LONGITUD_MINIMA_PASSWORD) {
			return Optional.of("La contraseña debe tener al menos 12 caracteres.");
		}
		if (password.equals(username)) {
			return Optional.of("La contraseña debe ser distinta del usuario.");
		}
		return Optional.empty();
	}

	static Optional<String> errorConfirmacion(String password, String confirmacion) {
		if (password == null ? confirmacion != null : !password.equals(confirmacion)) {
			return Optional.of("Las contraseñas no coinciden.");
		}
		return Optional.empty();
	}

	static Optional<String> errorNombre(String nombre) {
		if (nombre == null || nombre.isBlank()) {
			return Optional.of("Este campo es obligatorio.");
		}
		return Optional.empty();
	}

}
