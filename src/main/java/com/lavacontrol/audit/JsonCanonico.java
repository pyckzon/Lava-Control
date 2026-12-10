package com.lavacontrol.audit;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * JSON canónico: claves ordenadas alfabéticamente (de forma recursiva) y sin
 * espacios. Dos serializaciones del mismo dato producen exactamente el mismo
 * texto, condición necesaria para la cadena de hash de auditoría.
 */
public final class JsonCanonico {

	private static final ObjectMapper MAPEADOR = new ObjectMapper();

	private JsonCanonico() {
	}

	/**
	 * Convierte un mapa a JSON canónico. Las claves anidadas también se ordenan.
	 */
	public static String deMapa(Map<String, ?> valores) {
		Objects.requireNonNull(valores, "el mapa no puede ser nulo");
		return escribir(ordenar(MAPEADOR.valueToTree(valores)));
	}

	/**
	 * Normaliza un JSON existente a su forma canónica.
	 *
	 * @throws IllegalArgumentException si el texto no es JSON válido
	 */
	public static String canonizar(String json) {
		Objects.requireNonNull(json, "el JSON no puede ser nulo");
		JsonNode nodo;
		try {
			nodo = MAPEADOR.readTree(json);
		} catch (JacksonException e) {
			throw new IllegalArgumentException("JSON inválido: " + e.getOriginalMessage(), e);
		}
		if (nodo == null || nodo.isMissingNode()) {
			throw new IllegalArgumentException("JSON inválido: contenido vacío");
		}
		return escribir(ordenar(nodo));
	}

	private static JsonNode ordenar(JsonNode nodo) {
		if (nodo.isObject()) {
			List<String> claves = new ArrayList<>();
			claves.addAll(nodo.propertyNames());
			Collections.sort(claves);
			ObjectNode limpio = MAPEADOR.createObjectNode();
			for (String clave : claves) {
				limpio.set(clave, ordenar(nodo.get(clave)));
			}
			return limpio;
		}
		if (nodo.isArray()) {
			ArrayNode limpio = MAPEADOR.createArrayNode();
			for (JsonNode hijo : nodo) {
				limpio.add(ordenar(hijo));
			}
			return limpio;
		}
		return nodo;
	}

	private static String escribir(JsonNode nodo) {
		try {
			return MAPEADOR.writeValueAsString(nodo);
		} catch (JacksonException e) {
			throw new IllegalArgumentException("JSON no serializable: " + e.getOriginalMessage(), e);
		}
	}

}
