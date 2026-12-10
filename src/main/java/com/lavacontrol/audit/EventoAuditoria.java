package com.lavacontrol.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Evento persistido en {@code evento_auditoria} con su encadenado de hash.
 * La tabla es append-only: los eventos nunca se modifican ni se borran.
 */
public record EventoAuditoria(
		long id,
		String entidad,
		String entidadId,
		String accion,
		Long actorId,
		Instant ocurridoAt,
		String antes,
		String despues,
		String hashAnterior,
		String hashActual) {

	public EventoAuditoria {
		if (id < 1) {
			throw new IllegalArgumentException("el id del evento debe ser positivo");
		}
		Objects.requireNonNull(entidad, "la entidad no puede ser nula");
		Objects.requireNonNull(entidadId, "la entidad_id no puede ser nula");
		Objects.requireNonNull(accion, "la acción no puede ser nula");
		Objects.requireNonNull(ocurridoAt, "la fecha de ocurrencia no puede ser nula");
		Objects.requireNonNull(hashAnterior, "hash_anterior no puede ser nulo");
		Objects.requireNonNull(hashActual, "hash_actual no puede ser nulo");
	}

}
