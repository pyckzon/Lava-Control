package com.lavacontrol.audit;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Acceso a {@code evento_auditoria}. La tabla es append-only: solo existen
 * inserción y lectura.
 */
public interface AuditoriaRepository {

	/** Hash del evento más reciente; vacío si aún no hay eventos. */
	Optional<String> hashUltimo();

	/** Inserta el evento y lo devuelve con el id asignado por la base. */
	EventoAuditoria insertar(NuevoEventoAuditoria nuevo);

	/** Todos los eventos en orden ascendente de id, para verificar la cadena. */
	List<EventoAuditoria> todasPorOrdenDeId();

	/**
	 * Búsqueda paginada para la pantalla de auditoría. Cada filtro es opcional
	 * ({@code null} = sin filtro).
	 *
	 * @param actor username del actor (sin distinguir mayúsculas)
	 */
	List<AuditoriaFila> buscar(String entidad, String accion, String actor,
			Instant desde, Instant hasta, int limite, int offset);

	/**
	 * Eventos de una entidad+id concretos, de más reciente a más antiguo
	 * (historial de una orden): la consulta filtra en SQL, sin límite
	 * global previo que pueda truncar por eventos ajenos.
	 */
	List<AuditoriaFila> porEntidadYId(String entidad, String entidadId, int limite);

	/** Total de eventos que coinciden con los filtros (para paginación). */
	long contar(String entidad, String accion, String actor, Instant desde, Instant hasta);

}
