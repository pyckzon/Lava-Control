package com.lavacontrol.catalogo;

import java.util.ArrayList;
import java.util.List;

/**
 * Servicio del catálogo con sus variantes y, cuando aplica, sus tramos de
 * precio por cantidad.
 *
 * <p>La <em>regla de venta</em> (ADR-046, ADR-049, spec §5.4 y §5.6) vive
 * aquí: un servicio aparece en la captura de la orden solo si está activo y,
 * además, tiene al menos una variante activa con precio positivo, es de tipo
 * {@code PRECIO_VARIABLE} o tiene al menos un tramo activo con precio
 * positivo. Cualquier otro caso es un <strong>borrador</strong>: se ve en
 * {@code /catalogo} pero no se puede vender. Es la defensa contra vender a
 * precio cero con un catálogo a medio configurar.</p>
 */
public record Servicio(
		long id,
		String codigo,
		String nombre,
		TipoCalculo tipo,
		long minimoGramos,
		long minimoCentavos,
		boolean requiereAutorizacion,
		boolean permitePromocion,
		boolean activo,
		int orden,
		List<VarianteServicio> variantes,
		List<Tramo> tramos) {

	/** Servicio sin tramos: solo el planchado se cobra por tabla (ADR-049). */
	public Servicio(long id, String codigo, String nombre, TipoCalculo tipo,
			long minimoGramos, long minimoCentavos, boolean requiereAutorizacion,
			boolean permitePromocion, boolean activo, int orden,
			List<VarianteServicio> variantes) {
		this(id, codigo, nombre, tipo, minimoGramos, minimoCentavos, requiereAutorizacion,
				permitePromocion, activo, orden, variantes, List.of());
	}

	public Servicio {
		variantes = variantes == null ? List.of() : List.copyOf(variantes);
		tramos = tramos == null ? List.of() : List.copyOf(tramos);
	}

	/**
	 * La tabla de tramos completa, de 1 a 12 unidades: los huecos se rellenan
	 * con filas vacías (id 0, precio 0) para que la pantalla de administración
	 * siempre capture los 12 precios y el guardado pueda reparar la tabla
	 * (ADR-049). Un tramo fuera del rango se ignora aquí; los que están de baja
	 * sí se muestran, porque guardar los reactiva.
	 */
	public List<Tramo> tablaTramos() {
		Tramo[] filas = new Tramo[Tramo.MAX_UNIDADES];
		for (Tramo tramo : tramos) {
			if (tramo.desde() >= 1 && tramo.desde() <= Tramo.MAX_UNIDADES) {
				filas[tramo.desde() - 1] = tramo;
			}
		}
		List<Tramo> tabla = new ArrayList<>(Tramo.MAX_UNIDADES);
		for (int unidades = 1; unidades <= Tramo.MAX_UNIDADES; unidades++) {
			Tramo fila = filas[unidades - 1];
			tabla.add(fila != null ? fila
					: new Tramo(0, id, unidades, unidades, 0, false, unidades));
		}
		return List.copyOf(tabla);
	}

	/**
	 * ¿Se le puede cobrar, sin mirar si está activo? Al menos una variante
	 * activa con precio positivo, o tipo {@code PRECIO_VARIABLE} (costura y
	 * tintorería, ADR-055): esa variante se cobra lo que acuerde el
	 * operador. También sirve un servicio con tramos: el planchado no tiene
	 * precio propio en sus variantes, el precio lo pone la tabla de tramos
	 * (ADR-049). El domicilio ({@code DOMICILIO_KM}, ADR-055) es cobrable
	 * aunque no tenga variante: su costo lo pone el panel de km de la
	 * captura y esta fila solo gatea el botón «+ Servicio a Domicilio»; como
	 * línea de orden lo sigue rechazando la calculadora (spec §7.1.1).
	 */
	public boolean cobrable() {
		if (tipo == TipoCalculo.PRECIO_VARIABLE) {
			return true;
		}
		if (tipo == TipoCalculo.DOMICILIO_KM) {
			return true;
		}
		if (variantes.stream().anyMatch(VarianteServicio::vendible)) {
			return true;
		}
		return tramos.stream().anyMatch(Tramo::vendible);
	}

	/** Regla de venta completa: activo y cobrable. */
	public boolean vendible() {
		return activo && cobrable();
	}

	/**
	 * Estado que muestra {@code /catalogo}: {@code Activo} si se puede vender,
	 * {@code Borrador} si está activo sin precio válido e {@code Inactivo} si
	 * está desactivado.
	 */
	public String estado() {
		if (!activo) {
			return "Inactivo";
		}
		return vendible() ? "Activo" : "Borrador";
	}

}
