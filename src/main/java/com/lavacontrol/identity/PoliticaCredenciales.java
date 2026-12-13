package com.lavacontrol.identity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Política única de credenciales (spec §6, ADR-054): username de 3 a 32
 * caracteres en {@code [a-z0-9._-]}, nombre obligatorio, confirmación
 * coincidente y contraseña distinta del username. La longitud mínima depende
 * del <strong>rol destino</strong>: 8 caracteres para Administrador y 5 para
 * Operador y Soporte. Sin reglas de símbolos ni de mayúsculas.
 *
 * <p>La usan el alta del primer administrador (siempre {@link Rol#ADMINISTRADOR}),
 * la alta de usuarios y el reset de contraseña: una sola implementación de la
 * regla, sin duplicar lógica. Un rol {@code null} —solo posible cuando el rol
 * llega inválido desde el formulario— se valida con el mínimo más estricto,
 * para que un valor malformado nunca debilite la regla.</p>
 */
public final class PoliticaCredenciales {

	private static final Pattern USERNAME = Pattern.compile("^[a-z0-9._-]{3,32}$");

	/** Administrador configura negocio, catálogo y usuarios (ADR-054). */
	private static final int LONGITUD_MINIMA_ADMINISTRADOR = 8;

	/** Operador atiende el mostrador y Soporte diagnostica (ADR-054). */
	private static final int LONGITUD_MINIMA_OTROS_ROLES = 5;

	private PoliticaCredenciales() {
	}

	/**
	 * Valida los cuatro campos según el rol destino y devuelve los errores por
	 * campo (vacío si todo está bien). El orden de los errores es el orden de
	 * validación.
	 *
	 * @param rol rol que recibirá el usuario; {@code null} aplica el mínimo más
	 *            estricto (8)
	 */
	public static Map<String, String> validar(String username, String password,
			String confirmacion, String nombre, Rol rol) {
		LinkedHashMap<String, String> errores = new LinkedHashMap<>();
		errorUsername(username).ifPresent(mensaje -> errores.put("username", mensaje));
		errorPassword(password, username, rol).ifPresent(mensaje -> errores.put("password", mensaje));
		errorConfirmacion(password, confirmacion)
			.ifPresent(mensaje -> errores.put("confirmacion", mensaje));
		errorNombre(nombre).ifPresent(mensaje -> errores.put("nombre", mensaje));
		return errores;
	}

	/**
	 * Longitud mínima de la contraseña para el rol dado. Es la misma regla que
	 * aplica {@link #validar}: el rol {@code null} pide 8.
	 */
	static int longitudMinima(Rol rol) {
		return (rol == null || rol == Rol.ADMINISTRADOR)
				? LONGITUD_MINIMA_ADMINISTRADOR
				: LONGITUD_MINIMA_OTROS_ROLES;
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

	static Optional<String> errorPassword(String password, String username, Rol rol) {
		if (password == null || password.isEmpty()) {
			return Optional.of("Este campo es obligatorio.");
		}
		int minima = longitudMinima(rol);
		if (password.length() < minima) {
			return Optional.of("La contraseña debe tener al menos " + minima + " caracteres.");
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
