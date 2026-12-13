package com.lavacontrol.catalogo;

import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.ReglaNegocioException;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Cálculo del planchado por tramos (ADR-049, spec §7.1): el subtotal de un
 * servicio con tramos sale de la suma de unidades de la orden, y el subtotal
 * de cada línea es su proporción redondeada. Pura y sin Spring: se prueba sin
 * contexto y sin base.
 */
public final class CalculadoraTramo {

	/** Unidades por docena: a partir de 13, cada docena completa cuesta el tramo 12. */
	static final int DOCENA = 12;

	private CalculadoraTramo() {
	}

	/**
	 * Precio de la orden por sus unidades. Hasta 12 manda el tramo activo que
	 * las contiene; a partir de 13, cada docena completa al precio del tramo 12
	 * más el resto con la misma tabla ({@code 13 = 12000 + 1500 = 13500}). Un
	 * resto en cero no agrega nada ({@code 24 = 2 × 12000}).
	 *
	 * @param unidades      suma de {@code cantidad × unidades_tramo} de las líneas
	 * @param tramosActivos tramos del servicio con los que se calcula
	 * @return el subtotal en centavos
	 * @throws ReglaNegocioException si las unidades no son positivas o ningún
	 *                               tramo activo con precio las contiene
	 */
	public static long subtotal(int unidades, List<Tramo> tramosActivos) {
		Objects.requireNonNull(tramosActivos, "la lista de tramos no puede ser nula");
		if (unidades <= 0) {
			throw new ReglaNegocioException("Las unidades deben ser mayores que cero.");
		}
		if (unidades <= DOCENA) {
			return precioDe(unidades, tramosActivos);
		}
		long docenas = unidades / DOCENA;
		int resto = unidades % DOCENA;
		long total = Math.multiplyExact(docenas, precioDe(DOCENA, tramosActivos));
		return resto == 0 ? total : Math.addExact(total, precioDe(resto, tramosActivos));
	}

	/**
	 * Reparte un subtotal entre las líneas según su parte de unidades, con
	 * redondeo mitad hacia arriba; la última línea absorbe la diferencia para
	 * que la suma sea exacta (spec §7.1).
	 *
	 * @param subtotal         subtotal del servicio en centavos, mayor que cero
	 * @param unidadesPorLinea unidades de cada línea, todas mayores que cero
	 * @return un monto por línea, en el mismo orden, cuya suma es exactamente
	 *         {@code subtotal}
	 * @throws ReglaNegocioException si el subtotal o las líneas no son positivos
	 */
	public static List<Long> prorratear(long subtotal, List<Integer> unidadesPorLinea) {
		Objects.requireNonNull(unidadesPorLinea, "la lista de líneas no puede ser nula");
		if (subtotal <= 0) {
			throw new ReglaNegocioException("El subtotal debe ser mayor que cero.");
		}
		if (unidadesPorLinea.isEmpty()) {
			throw new ReglaNegocioException("No hay líneas para repartir el subtotal.");
		}
		long totalUnidades = 0;
		for (Integer unidades : unidadesPorLinea) {
			if (unidades == null || unidades <= 0) {
				throw new ReglaNegocioException("Cada línea debe tener al menos una unidad.");
			}
			totalUnidades = Math.addExact(totalUnidades, unidades);
		}

		List<Long> repartido = new ArrayList<>(unidadesPorLinea.size());
		long repartidoHastaAhora = 0;
		for (int i = 0; i < unidadesPorLinea.size() - 1; i++) {
			long parte = Dinero.redondearMitadArriba(
					Math.multiplyExact(subtotal, unidadesPorLinea.get(i)), totalUnidades);
			repartido.add(parte);
			repartidoHastaAhora = Math.addExact(repartidoHastaAhora, parte);
		}
		long ultima = Math.subtractExact(subtotal, repartidoHastaAhora);
		if (ultima < 0) {
			// Solo pasa con una llamada incoherente: el subtotal no alcanza
			// para las líneas recibidas. Mejor rechazarlo que persistir un
			// monto negativo que la base rechazaría a medias.
			throw new ReglaNegocioException(
					"El subtotal no alcanza para repartirlo entre las líneas indicadas.");
		}
		repartido.add(ultima);
		return List.copyOf(repartido);
	}

	/** El precio del tramo activo que contiene esas unidades, o rechazo. */
	private static long precioDe(int unidades, List<Tramo> tramos) {
		for (Tramo tramo : tramos) {
			if (tramo.vendible() && tramo.contiene(unidades)) {
				return tramo.precioTotalCentavos();
			}
		}
		throw new ReglaNegocioException(
				"No hay un tramo activo que contenga " + unidades + " unidades.");
	}

}
