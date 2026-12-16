package com.lavacontrol.audit;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Doble sin base de datos de {@link AuditoriaRepository} para las pruebas de unidad
 * de la cadena de hash. Permite además simular un fallo de escritura
 * ({@link #fallarAlInsertar()}) y una alteración de los eventos ya
 * guardados ({@link #alterarUltimo(String)}).
 */
public class AuditoriaRepositoryFalso implements AuditoriaRepository {

	private final List<EventoAuditoria> eventos = new ArrayList<>();
	private boolean fallarAlInsertar;

	/** Hace que la inserción falle, como si la base estuviera caída. */
	public void fallarAlInsertar() {
		this.fallarAlInsertar = true;
	}

	/** Cambia el contenido de un evento ya guardado sin tocar sus hashes. */
	public void alterar(long id, String despues) {
		for (int i = 0; i < eventos.size(); i++) {
			EventoAuditoria actual = eventos.get(i);
			if (actual.id() == id) {
				eventos.set(i, new EventoAuditoria(actual.id(), actual.entidad(),
						actual.entidadId(), actual.accion(), actual.actorId(),
						actual.ocurridoAt(), actual.antes(), despues, actual.hashAnterior(),
						actual.hashActual()));
				return;
			}
		}
		throw new IllegalStateException("no existe el evento id=" + id);
	}

	/** Rompe el encadenado cambiando el hash_anterior de un evento. */
	public void romperHashAnterior(long id, String hashAnterior) {
		for (int i = 0; i < eventos.size(); i++) {
			EventoAuditoria actual = eventos.get(i);
			if (actual.id() == id) {
				eventos.set(i, new EventoAuditoria(actual.id(), actual.entidad(),
						actual.entidadId(), actual.accion(), actual.actorId(),
						actual.ocurridoAt(), actual.antes(), actual.despues(), hashAnterior,
						actual.hashActual()));
				return;
			}
		}
		throw new IllegalStateException("no existe el evento id=" + id);
	}

	public List<EventoAuditoria> todosEnBase() {
		return List.copyOf(eventos);
	}

	@Override
	public Optional<String> hashUltimo() {
		return eventos.isEmpty() ? Optional.empty()
				: Optional.of(eventos.get(eventos.size() - 1).hashActual());
	}

	@Override
	public EventoAuditoria insertar(NuevoEventoAuditoria nuevo) {
		if (fallarAlInsertar) {
			throw new IllegalStateException("la base de auditoría no está disponible");
		}
		EventoAuditoria evento = new EventoAuditoria(eventos.size() + 1L, nuevo.entidad(),
				nuevo.entidadId(), nuevo.accion(), nuevo.actorId(), nuevo.ocurridoAt(),
				nuevo.antes(), nuevo.despues(), nuevo.hashAnterior(), nuevo.hashActual());
		eventos.add(evento);
		return evento;
	}

	@Override
	public List<EventoAuditoria> todasPorOrdenDeId() {
		return List.copyOf(eventos);
	}

	@Override
	public List<AuditoriaFila> buscar(String entidad, String accion, String actor,
			Instant desde, Instant hasta, int limite, int offset) {
		if (actor != null) {
			throw new UnsupportedOperationException(
					"el doble sin base no resuelve el nombre del actor");
		}
		return filtrar(entidad, accion, desde, hasta).stream()
			.skip(offset)
			.limit(limite)
			.map(e -> new AuditoriaFila(e, null))
			.toList();
	}

	@Override
	public List<AuditoriaFila> porEntidadYId(String entidad, String entidadId, int limite) {
		List<EventoAuditoria> resultado = new ArrayList<>();
		for (int i = eventos.size() - 1; i >= 0 && resultado.size() < limite; i--) {
			EventoAuditoria evento = eventos.get(i);
			if (evento.entidad().equals(entidad) && evento.entidadId().equals(entidadId)) {
				resultado.add(evento);
			}
		}
		return resultado.stream()
			.map(e -> new AuditoriaFila(e, null))
			.toList();
	}

	@Override
	public long contar(String entidad, String accion, String actor, Instant desde, Instant hasta) {
		if (actor != null) {
			throw new UnsupportedOperationException(
					"el doble sin base no resuelve el nombre del actor");
		}
		return filtrar(entidad, accion, desde, hasta).size();
	}

	private List<EventoAuditoria> filtrar(String entidad, String accion, Instant desde,
			Instant hasta) {
		List<EventoAuditoria> resultado = new ArrayList<>();
		for (EventoAuditoria evento : eventos) {
			boolean coincideEntidad = entidad == null || evento.entidad().equals(entidad);
			boolean coincideAccion = accion == null || evento.accion().equals(accion);
			boolean coincideDesde = desde == null || !evento.ocurridoAt().isBefore(desde);
			boolean coincideHasta = hasta == null || !evento.ocurridoAt().isAfter(hasta);
			if (coincideEntidad && coincideAccion && coincideDesde && coincideHasta) {
				resultado.add(evento);
			}
		}
		return resultado;
	}

}
