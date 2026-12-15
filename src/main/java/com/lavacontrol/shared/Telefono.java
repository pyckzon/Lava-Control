package com.lavacontrol.shared;

import java.util.regex.Pattern;

/**
 * Regla de teléfono del negocio (ADR-058): <strong>exactamente10 dígitos</strong>
 * {@code [0-9]{10}}, sin espacios, guiones, paréntesis ni símbolos. Aplica al
 * capturar o editar el teléfono del <strong>cliente</strong> y del
 * <strong>negocio</strong> ({@code /setup} y {@code /negocio}).
 *
 * <p>La validación es sobre el valor <strong>tal cual viene</strong>: no se
 * recortan espacios ni se quitan caracteres en silencio —el error le dice al
 * mostrador qué escribir—. Un campo <strong>opcional</strong> (el del cliente)
 * puede venir vacío: eso significa «sin teléfono» y no activa el chequeo de
 * duplicado. La <strong>búsqueda</strong> no cambia: sigue normalizando a
 * dígitos y tolerando parciales y formas de escribirlo.</p>
 */
public final class Telefono {

	/** Motivo único de rechazo, junto al campo (cliente y negocio). */
	public static final String MENSAJE =
			"Escriba un teléfono de 10 dígitos, sin espacios ni símbolos.";

	private static final Pattern DIEZ_DIGITOS = Pattern.compile("[0-9]{10}");

	private Telefono() {
	}

	/** ¿Viene informado? Vacío (o {@code null}) = sin teléfono. */
	public static boolean informado(String valor) {
		return valor != null && !valor.isEmpty();
	}

	/** ¿Tiene exactamente10 dígitos y nada más? */
	public static boolean exactosDiez(String valor) {
		return valor != null && DIEZ_DIGITOS.matcher(valor).matches();
	}

}
