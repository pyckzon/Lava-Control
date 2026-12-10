package com.lavacontrol.audit;

import java.time.Instant;
import java.util.Objects;

/**
 * Evento aún no persistido: contiene todo lo necesario para calcular el hash
 * y insertarlo; el id lo asigna la base.
 */
public record NuevoEventoAuditoria(
		String entidad,
		String entidadId,
		String accion,
		Long actorId,
		Instant ocurridoAt,
		String antes,
		String despues,
		String hashAnterior,
		String hashActual) {

	public NuevoEventoAuditoria {
		Objects.requireNonNull(entidad, "la entidad no puede ser nula");
		Objects.requireNonNull(entidadId, "la entidad_id no puede ser nula");
		Objects.requireNonNull(accion, "la acción no puede ser nula");
		Objects.requireNonNull(ocurridoAt, "la fecha de ocurrencia no puede ser nula");
		Objects.requireNonNull(hashAnterior, "hash_anterior no puede ser nulo");
		Objects.requireNonNull(hashActual, "hash_actual no puede ser nulo");
	}

}
