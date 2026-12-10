package com.lavacontrol.shared;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Errores de validación de formulario: un mensaje por campo, en el orden en
 * que se validaron. Los controladores la capturan y vuelven a pintar el
 * formulario con los mensajes junto al campo y en el resumen.
 */
public class ValidacionException extends RuntimeException {

	private final Map<String, String> errores;

	public ValidacionException(Map<String, String> errores) {
		super(resumir(errores));
		this.errores = Map.copyOf(new LinkedHashMap<>(errores));
	}

	/** Campo → mensaje de error. */
	public Map<String, String> errores() {
		return errores;
	}

	private static String resumir(Map<String, String> errores) {
		StringBuilder resumen = new StringBuilder();
		for (Map.Entry<String, String> error : errores.entrySet()) {
			if (resumen.length() > 0) {
				resumen.append("; ");
			}
			resumen.append(error.getKey()).append(": ").append(error.getValue());
		}
		return resumen.toString();
	}

}
