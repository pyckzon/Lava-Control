package com.lavacontrol.clientes;

import com.lavacontrol.shared.ConflictoException;

import java.util.List;

/**
 * El teléfono ya lo tiene un cliente activo y falta la confirmación explícita
 * (ADR-047). No es un bloqueo: una casa comparte número, así que la pantalla
 * muestra las coincidencias y ofrece "usar este cliente" o "crear de todos
 * modos".
 *
 * <p>Extiende {@link ConflictoException} para que, si algún controlador olvida
 * capturarla, la respuesta sea un 409 claro y no un 500.</p>
 */
public class TelefonoDuplicadoException extends ConflictoException {

	private static final String MENSAJE = "Ya existe un cliente con ese teléfono.";

	private final transient List<Cliente> coincidencias;

	public TelefonoDuplicadoException(List<Cliente> coincidencias) {
		super(MENSAJE);
		this.coincidencias = List.copyOf(coincidencias);
	}

	/** Clientes activos que ya usan ese teléfono, para mostrarlos. */
	public List<Cliente> coincidencias() {
		return coincidencias;
	}

}
