package com.lavacontrol.order;

import com.lavacontrol.shared.ReglaNegocioException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Costo de entrega a domicilio, puro y sin Spring (plan §5.1.3, ADR-055 y
 * ADR-056):
 *
 * <pre>
 * viaje   = km_ida × factor_viaje     (4 = recoger y entregar; 2 = solo entrega)
 * litros  = viaje / rendimiento_km_l  (8 km/l)
 * gasolina= litros × precio_litro     ($24.00)
 * costo   = gasolina × (1 + margen)   (35 %)
 * cargo   = max(minimo, ceil_a_peso(costo))  ($30.00 mínimo)
 * </pre>
 *
 * <p>Aritmética entera exacta: los km llegan en <strong>metros</strong> —con
 * máximo 3 decimales de km, que es lo que admite la captura—, el factor viene
 * del {@link ModoDomicilio} (validado por el propio enum: solo4 o2) y todos
 * los demás factores son enteros. El redondeo es <strong>hacia arriba al
 * peso</strong> (100 ¢) y <strong>después</strong> se aplica el mínimo, como
 * en el plan. El modo, el factor, los parámetros y el desglose solo viven en
 * el snapshot de la orden; la pantalla, la nota y los tickets muestran
 * únicamente el costo final.</p>
 */
public final class CalculadoraDomicilio {

	/**
	 * Parámetros del cálculo (sin el factor: ese lo pone el modo); los
	 * valores por defecto son los de §5.1.3.
	 */
	public record Parametros(int rendimientoKmL, long precioLitroCentavos,
			int margenPorCiento, long minimoCentavos) {

		public Parametros {
			if (rendimientoKmL <= 0) {
				throw new IllegalArgumentException(
						"El rendimiento debe ser mayor que cero: " + rendimientoKmL);
			}
			if (precioLitroCentavos <= 0) {
				throw new IllegalArgumentException(
						"El precio del litro debe ser mayor que cero: " + precioLitroCentavos);
			}
			if (margenPorCiento < 0) {
				throw new IllegalArgumentException(
						"El margen no puede ser negativo: " + margenPorCiento);
			}
			if (minimoCentavos <= 0) {
				throw new IllegalArgumentException(
						"El mínimo de cobro debe ser mayor que cero: " + minimoCentavos);
			}
		}

	}

	/**
	 * Resultado del cálculo. {@code litrosMillilitros} es informativo para el
	 * snapshot (división entera); el cobro sale siempre de
	 * {@link #costoCentavos()}.
	 */
	public record Resultado(ModoDomicilio modo, long metros, long viajeMetros,
			long litrosMillilitros, boolean minimoAplicado, long costoCentavos,
			Parametros parametros) {

		/** El factor de viaje usado, derivado del modo (4 o2). */
		public int factorViaje() {
			return modo.factorViaje();
		}

	}

	private CalculadoraDomicilio() {
	}

	/**
	 * Calcula el cargo por entrega (plan §5.1.3, ADR-055 y ADR-056).
	 *
	 * @param metros distancia de ida en metros (km con hasta 3 decimales)
	 * @param modo   modo de entrega; de él sale el factor validado (4 o2)
	 * @param p      parámetros vigentes al momento de capturar
	 * @return el cargo exacto, con el mínimo aplicado cuando corresponde
	 * @throws ReglaNegocioException si los metros no son positivos o si la
	 *                               aritmética exacta desborda
	 */
	public static Resultado calcular(long metros, ModoDomicilio modo, Parametros p) {
		Objects.requireNonNull(p, "los parámetros no pueden ser nulos");
		Objects.requireNonNull(modo, "el modo de entrega no puede ser nulo");
		if (metros <= 0) {
			throw new ReglaNegocioException(
					"La distancia de ida debe ser mayor que cero kilómetros.");
		}
		try {
			long viajeMetros = Math.multiplyExact(metros, modo.factorViaje());
			// costo_centavos exacto = viaje_km / rendimiento × precio × (100 +
			// margen) / 100 = viajeMetros × precio × (100 + margen) / (1000 ×
			// rendimiento × 100). Se redondea HACIA ARRIBA al peso (100 ¢)
			// antes del mínimo: pesos = ceil(num / (den × 100)).
			long numerador = Math.multiplyExact(
					Math.multiplyExact(viajeMetros, p.precioLitroCentavos()),
					100 + p.margenPorCiento());
			long denominador = 1000L * p.rendimientoKmL() * 100L;
			long porPeso = denominador * 100L;
			long pesos = (numerador + porPeso - 1) / porPeso;
			long costo = Math.multiplyExact(pesos, 100L);
			boolean minimo = costo < p.minimoCentavos();
			long cargo = Math.max(costo, p.minimoCentavos());
			long litrosMillilitros = viajeMetros / p.rendimientoKmL();
			return new Resultado(modo, metros, viajeMetros, litrosMillilitros, minimo, cargo, p);
		}
		catch (ArithmeticException ex) {
			throw new ReglaNegocioException(
					"La distancia o los parámetros de domicilio exceden el rango permitido.",
					ex);
		}
	}

	/**
	 * Snapshot interno del cálculo para {@code orden.domicilio_detalle}
	 * (ADR-055 y ADR-056): modo, factor, km, parámetros usados, desglose y
	 * cargo. Nunca se muestra en pantalla, en la nota ni en los tickets.
	 */
	public static Map<String, Object> snapshot(Resultado r) {
		Objects.requireNonNull(r, "el resultado no puede ser nulo");
		Map<String, Object> detalle = new LinkedHashMap<>();
		detalle.put("modo", r.modo().name());
		detalle.put("factor_viaje", r.factorViaje());
		detalle.put("metros_ida", r.metros());
		detalle.put("viaje_metros", r.viajeMetros());
		detalle.put("litros_millilitros", r.litrosMillilitros());
		detalle.put("costo_centavos", r.costoCentavos());
		detalle.put("minimo_aplicado", r.minimoAplicado());
		detalle.put("rendimiento_km_l", r.parametros().rendimientoKmL());
		detalle.put("precio_litro_centavos", r.parametros().precioLitroCentavos());
		detalle.put("margen_por_ciento", r.parametros().margenPorCiento());
		detalle.put("minimo_centavos", r.parametros().minimoCentavos());
		return detalle;
	}

}
