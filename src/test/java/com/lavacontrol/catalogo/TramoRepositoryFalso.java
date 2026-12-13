package com.lavacontrol.catalogo;

import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Doble en memoria de {@link TramoRepository} para las pruebas de unidad de
 * {@link TramoService}. Reproduce lo justo de SQLite: los tramos se agrupan por
 * servicio, se leen en orden de unidades, nada se borra (solo se desactiva) y
 * un {@code desde} repetido dentro del mismo servicio falla como lo haría el
 * índice único {@code UNIQUE (servicio_id, desde)}. Cuenta las escrituras para
 * comprobar que una tabla inválida no escribe nada.
 */
public class TramoRepositoryFalso implements TramoRepository {

	private final Map<Long, List<Tramo>> porServicio = new LinkedHashMap<>();
	private long ultimoTramoId;
	private int escrituras;

	/** Cuántas filas se han escrito (insertar, actualizar o desactivar). */
	public int escrituras() {
		return escrituras;
	}

	@Override
	public List<Tramo> listarPorServicio(long servicioId) {
		List<Tramo> tramos = porServicio.get(servicioId);
		if (tramos == null) {
			return List.of();
		}
		return tramos.stream()
			.sorted((a, b) -> Integer.compare(a.desde(), b.desde()))
			.toList();
	}

	@Override
	public List<Tramo> listarTodos() {
		return porServicio.values().stream()
			.flatMap(List::stream)
			.toList();
	}

	@Override
	public long insertar(long servicioId, int desde, int hasta, long precioTotalCentavos,
			int orden) {
		boolean repetido = listarPorServicio(servicioId).stream()
			.anyMatch(t -> t.desde() == desde);
		if (repetido) {
			throw new DuplicateKeyException(
					"UNIQUE constraint failed: servicio_tramo.servicio_id, servicio_tramo.desde");
		}
		escrituras++;
		long id = ++ultimoTramoId;
		porServicio.computeIfAbsent(servicioId, clave -> new ArrayList<>())
			.add(new Tramo(id, servicioId, desde, hasta, precioTotalCentavos, true, orden));
		return id;
	}

	@Override
	public void actualizar(long id, int desde, int hasta, long precioTotalCentavos, int orden) {
		for (Map.Entry<Long, List<Tramo>> entrada : porServicio.entrySet()) {
			List<Tramo> tramos = entrada.getValue();
			for (int i = 0; i < tramos.size(); i++) {
				Tramo tramo = tramos.get(i);
				if (tramo.id() == id) {
					escrituras++;
					tramos.set(i, new Tramo(tramo.id(), tramo.servicioId(), desde, hasta,
							precioTotalCentavos, true, orden));
					return;
				}
			}
		}
		throw new IllegalStateException("no existe el tramo id=" + id);
	}

	@Override
	public void desactivar(long id) {
		for (List<Tramo> tramos : porServicio.values()) {
			for (int i = 0; i < tramos.size(); i++) {
				Tramo tramo = tramos.get(i);
				if (tramo.id() == id) {
					escrituras++;
					tramos.set(i, new Tramo(tramo.id(), tramo.servicioId(), tramo.desde(),
							tramo.hasta(), tramo.precioTotalCentavos(), false, tramo.orden()));
					return;
				}
			}
		}
		throw new IllegalStateException("no existe el tramo id=" + id);
	}

	/** Siembra una tabla ya existente, como la que deja {@code V7}. */
	public void sembrar(long servicioId, long... precios) {
		List<Tramo> tabla = new ArrayList<>();
		for (int i = 0; i < precios.length; i++) {
			tabla.add(new Tramo(++ultimoTramoId, servicioId, i + 1, i + 1, precios[i], true,
					i + 1));
		}
		porServicio.put(servicioId, tabla);
	}

}
