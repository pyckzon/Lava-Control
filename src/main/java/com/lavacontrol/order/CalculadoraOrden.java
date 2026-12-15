package com.lavacontrol.order;

import com.lavacontrol.catalogo.CalculadoraTramo;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.Peso;
import com.lavacontrol.shared.ReglaNegocioException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Cálculo puro de la orden (spec §7): determinista, sin Spring y sin base.
 * Recibe líneas con el snapshot de servicio, variante y precio ya resuelto por
 * el servidor —el navegador nunca manda precios validados— y devuelve, por
 * línea, subtotal, peso facturable, comisión e IVA; y para la orden, subtotal,
 * ahorro, domicilio, total e IVA.
 *
 * <p>Reglas que sostiene (spec §7.1, ADR-038 y ADR-049):</p>
 * <ul>
 * <li>{@code POR_KG}: cantidad 1; peso facturable = máximo entre el
 * capturado y el mínimo en gramos; bruto redondeado mitad hacia arriba sobre
 * 1000; subtotal = máximo entre bruto y el mínimo en centavos.
 * <strong>Cero kilos se rechaza</strong>, salvo el <strong>secado marcado
 * como pendiente</strong> («por pesar en seco», ADR-056), que entra con
 * subtotal 0 y espera la báscula.</li>
 * <li>Tamaños y piezas: precio de la variante × cantidad × multiplicador,
 * con mínimo en centavos; sin peso.</li>
 * <li>Servicio con tramos (planchado): el tramo se elige con la suma de
 * unidades de <strong>todas</strong> las líneas del servicio y el subtotal se
 * prorratea entre ellas; la comisión es lineal por cantidad, sin multiplicar
 * por {@code unidadesTramo} y sin prorratear el descuento. Su precio viene de
 * la tabla: una variante con precio 0 no se rechaza.</li>
 * <li>{@code PRECIO_VARIABLE}: cantidad 1, monto capturado sin peso.</li>
 * <li>IVA de la orden = {@code roundHalfUp(total × 16, 116)}, informativo y
 * nunca la suma de los IVA de las líneas.</li>
 * <li>Todo desborde de enteros exactos se convierte en rechazo de negocio,
 * nunca en un monto parcial.</li>
 * </ul>
 *
 * <p>{@code POR_ARTICULO} y {@code DOMICILIO_KM} no son seleccionables en
 * Fase 1: la calculadora los rechaza en la validación, <strong>antes de la
 * rama de tramos</strong>, con el motivo del tipo; así un tipo no disponible
 * que traiga tabla nunca llega a calcular dinero.</p>
 */
public final class CalculadoraOrden {

	/** IVA incluido 16 %: numerador 16 sobre 116 (ADR-038, spec §7.1). */
	private static final long IVA_NUMERADOR = 16;

	private static final long IVA_DENOMINADOR = 116;

	/** Gramos en un kilo: el precio por kilo se divide entre 1000 (spec §7.1). */
	private static final long GRAMOS_POR_KILO = 1000;

	private CalculadoraOrden() {
	}

	/**
	 * Calcula la orden sin ahorro ni domicilio: ambos en 0 durante Fase 1.
	 *
	 * @param lineas líneas con snapshot resuelto por el servidor
	 * @return subtotales, total e IVA de la orden
	 * @throws ReglaNegocioException si alguna regla de §7.1.1 se incumple o si
	 *                               un monto desborda el rango de {@code long}
	 */
	public static OrdenCalculada calcular(List<LineaOrden> lineas) {
		return calcular(lineas, 0L, 0L);
	}

	/**
	 * Calcula la orden. {@code ahorroCentavos} y {@code domicilioCentavos}
	 * valen 0 en Fase 1; se aceptan con validación no negativa para que la
	 * fórmula {@code total = subtotal − ahorro + domicilio} (spec §7.1) quede
	 * implementada desde el inicio. Se rechaza cualquier ahorro que supere el
	 * subtotal, aunque el domicilio lo compense.
	 *
	 * @param lineas            líneas con snapshot resuelto por el servidor
	 * @param ahorroCentavos    ahorro de promoción, no negativo; 0 en Fase 1
	 * @param domicilioCentavos domicilio, no negativo; 0 en Fase 1
	 * @return subtotales, total e IVA de la orden
	 * @throws ReglaNegocioException si alguna regla de §7.1.1 se incumple o si
	 *                               un monto desborda el rango de {@code long}
	 */
	public static OrdenCalculada calcular(List<LineaOrden> lineas, long ahorroCentavos,
			long domicilioCentavos) {
		try {
			return calcularInterno(lineas, ahorroCentavos, domicilioCentavos);
		}
		catch (ArithmeticException ex) {
			// Un desborde con operaciones exactas no se convierte en un monto
			// parcial: se rechaza la orden completa como regla de negocio.
			throw new ReglaNegocioException(
					"Los montos o las unidades de la orden exceden el rango permitido; "
							+ "revise cantidades y pesos.",
					ex);
		}
	}

	// ------------------------------------------------------------ cálculo

	private static OrdenCalculada calcularInterno(List<LineaOrden> lineas, long ahorroCentavos,
			long domicilioCentavos) {
		Objects.requireNonNull(lineas, "la lista de líneas no puede ser nula");
		if (lineas.isEmpty()) {
			throw new ReglaNegocioException("La orden debe tener al menos una línea.");
		}
		if (ahorroCentavos < 0) {
			throw new ReglaNegocioException("El ahorro no puede ser negativo.");
		}
		if (domicilioCentavos < 0) {
			throw new ReglaNegocioException("El domicilio no puede ser negativo.");
		}
		for (int i = 0; i < lineas.size(); i++) {
			LineaOrden linea = Objects.requireNonNull(lineas.get(i),
					"la orden no puede contener líneas nulas");
			validarLinea(linea, i + 1);
		}

		long[] subtotales = new long[lineas.size()];
		calcularLineasPorTramos(lineas, subtotales);
		for (int i = 0; i < lineas.size(); i++) {
			if (!esDeTramos(lineas.get(i).servicio())) {
				subtotales[i] = subtotalIndividual(lineas.get(i));
			}
		}
		for (int i = 0; i < subtotales.length; i++) {
			// El secado pendiente tiene subtotal 0 por diseño (ADR-056): no
			// cuenta para el total y no se rechaza por el mínimo.
			if (subtotales[i] <= 0 && !esPendiente(lineas.get(i))) {
				throw new ReglaNegocioException(
						"El subtotal de la línea " + (i + 1) + " debe ser mayor que cero.");
			}
		}

		List<LineaCalculada> calculadas = new ArrayList<>(lineas.size());
		Dinero subtotal = Dinero.CERO;
		for (int i = 0; i < lineas.size(); i++) {
			LineaOrden linea = lineas.get(i);
			Dinero sub = new Dinero(subtotales[i]);
			subtotal = subtotal.mas(sub);
			calculadas.add(new LineaCalculada(sub, new Peso(pesoFacturableGramos(linea)),
					comisionDe(linea), ivaDe(sub)));
		}

		Dinero ahorro = new Dinero(ahorroCentavos);
		Dinero domicilio = new Dinero(domicilioCentavos);
		// El ahorro no puede superar el subtotal aunque el domicilio lo
		// compense: es un rechazo de negocio directo (spec §7.1). Con ahorro
		// ≤ subtotal, ahorro ≥ 0 y domicilio ≥ 0, el total no puede quedar
		// negativo.
		if (ahorroCentavos > subtotal.centavos()) {
			throw new ReglaNegocioException("El ahorro no puede superar el subtotal de la orden.");
		}
		Dinero total = subtotal.menos(ahorro).mas(domicilio);
		return new OrdenCalculada(calculadas, subtotal, ahorro, domicilio, total, ivaDe(total));
	}

	/**
	 * Subtotal de una línea que no depende de la tabla de tramos (spec §7.1).
	 * La variante ya fue exigida y sus precios ya se validaron en
	 * {@link #validarLinea}. El secado pendiente (ADR-056) cuesta 0: espera
	 * la báscula y no genera importe.
	 */
	private static long subtotalIndividual(LineaOrden linea) {
		if (esPendiente(linea)) {
			return 0L;
		}
		Servicio servicio = linea.servicio();
		long minimo = servicio.minimoCentavos();
		return switch (servicio.tipo()) {
			case POR_KG -> {
				long bruto = Dinero.redondearMitadArriba(
						Math.multiplyExact(linea.variante().precioCentavos(),
								pesoFacturableGramos(linea)),
						GRAMOS_POR_KILO);
				yield Math.max(bruto, minimo);
			}
			case POR_TAMANO, POR_PIEZA, POR_PIEZA_GRANDE -> Math.max(
					Math.multiplyExact(
							Math.multiplyExact(linea.variante().precioCentavos(), linea.cantidad()),
							linea.multiplicador()),
					minimo);
			case PRECIO_VARIABLE -> Math.max(linea.montoCentavos(), minimo);
			case POR_ARTICULO, DOMICILIO_KM ->
				// Defensa por exhaustividad del enum: la validación ya
				// rechazó el servicio antes de llegar aquí (spec §7.1.1).
				throw new ReglaNegocioException(motivoNoDisponible(servicio));
		};
	}

	/**
	 * Subtotal de cada línea de los servicios con tramos: las unidades se
	 * suman por servicio, el tramo sale de la tabla con {@link CalculadoraTramo}
	 * y el subtotal se prorratea entre las líneas, con la última absorbiendo el
	 * redondeo para que la suma sea exacta (spec §7.1).
	 */
	private static void calcularLineasPorTramos(List<LineaOrden> lineas, long[] subtotales) {
		Map<Long, List<Integer>> porServicio = new LinkedHashMap<>();
		for (int i = 0; i < lineas.size(); i++) {
			if (esDeTramos(lineas.get(i).servicio())) {
				porServicio.computeIfAbsent(lineas.get(i).servicio().id(), id -> new ArrayList<>())
						.add(i);
			}
		}
		for (List<Integer> indices : porServicio.values()) {
			// Un mismo servicio se recibe con el mismo snapshot en todas sus
			// líneas: el tramo se calcula una sola vez por servicio.
			Servicio servicio = lineas.get(indices.get(0)).servicio();
			List<Integer> unidadesPorLinea = new ArrayList<>(indices.size());
			int totalUnidades = 0;
			for (int indice : indices) {
				LineaOrden linea = lineas.get(indice);
				int unidades = Math.multiplyExact(linea.cantidad(),
						linea.variante().unidadesTramo());
				unidadesPorLinea.add(unidades);
				totalUnidades = Math.addExact(totalUnidades, unidades);
			}
			long subtotalServicio = CalculadoraTramo.subtotal(totalUnidades, servicio.tramos());
			List<Long> repartido = CalculadoraTramo.prorratear(subtotalServicio, unidadesPorLinea);
			for (int i = 0; i < indices.size(); i++) {
				subtotales[indices.get(i)] = repartido.get(i);
			}
		}
	}

	/** Peso facturable en gramos: solo en {@code POR_KG}; 0 en los demás. */
	private static long pesoFacturableGramos(LineaOrden linea) {
		if (esPendiente(linea)) {
			// El secado por pesar en seco aún no tiene kilos que facturar
			// (ADR-056).
			return 0L;
		}
		Servicio servicio = linea.servicio();
		return servicio.tipo() == TipoCalculo.POR_KG
				? Math.max(linea.peso().gramos(), servicio.minimoGramos())
				: 0L;
	}

	/**
	 * Comisión de la línea: lineal por cantidad sobre el precio de comisión de
	 * la variante, sin multiplicar por {@code unidadesTramo} ni prorratear el
	 * descuento del tramo (spec §7.1 y §5.6). Cero cuando la variante no
	 * define comisión.
	 *
	 * <p>En {@code PRECIO_VARIABLE} es siempre 0: la costura no comisiona y
	 * el monto capturado es todo lo que se cobra. Si el llamador trae una
	 * variante en la línea, se conserva el snapshot pero su comisión se
	 * ignora.</p>
	 */
	private static Dinero comisionDe(LineaOrden linea) {
		if (linea.servicio().tipo() == TipoCalculo.PRECIO_VARIABLE) {
			return Dinero.CERO;
		}
		if (esPendiente(linea)) {
			// Una línea que todavía no se cobra no comisiona (ADR-056): la
			// comisión se genera cuando la báscula define los kilos.
			return Dinero.CERO;
		}
		// La validación exige variante en todo tipo cobrado por precio y la
		// costura ya salió arriba: aquí la variante siempre existe.
		VarianteServicio variante = linea.variante();
		if (variante.precioComisionCentavos() == null) {
			return Dinero.CERO;
		}
		return new Dinero(Math.multiplyExact(linea.cantidad(), variante.precioComisionCentavos()));
	}

	/** Mensaje único de rechazo de un tipo no disponible en Fase 1 (spec §7.1.1). */
	private static String motivoNoDisponible(Servicio servicio) {
		return "El servicio \"" + servicio.nombre() + "\" no se puede facturar en esta versión: "
				+ servicio.tipo().motivoNoDisponible();
	}

	/** IVA de un monto, mitad hacia arriba; solo informativo (spec §7.1). */
	private static Dinero ivaDe(Dinero monto) {
		return new Dinero(Dinero.redondearMitadArriba(
				monto.multiplicar(IVA_NUMERADOR).centavos(), IVA_DENOMINADOR));
	}

	// --------------------------------------------------------- validación

	/**
	 * Un servicio es de tramos si el snapshot trae su tabla (ADR-049): el
	 * precio sale del tramo que corresponda a las unidades de la orden.
	 */
	private static boolean esDeTramos(Servicio servicio) {
		return !servicio.tramos().isEmpty();
	}

	/**
	 * Secado «por pesar en seco» (ADR-056): la marca puesta y el peso en 0.
	 * {@link #validarLinea} ya garantiza que la marca solo puede venir en el
	 * servicio {@code SECADO}; con peso capturado la línea es normal.
	 */
	private static boolean esPendiente(LineaOrden linea) {
		return linea.pendiente() && linea.peso().esCero();
	}

	/** Validaciones obligatorias por línea de la spec §7.1.1. */
	private static void validarLinea(LineaOrden linea, int posicion) {
		Servicio servicio = linea.servicio();
		if (linea.pendiente() && !"SECADO".equals(servicio.codigo())) {
			// La marca es exclusiva del secado (ADR-056): ningún otro tipo,
			// ni siquiera otro POR_KG, puede entrar con ella.
			throw new ReglaNegocioException(
					"La marca de secado pendiente solo aplica al servicio Secado.");
		}
		if (!servicio.activo()) {
			throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
					+ "\" está desactivado y no se puede agregar a la orden.");
		}
		if (servicio.minimoGramos() < 0) {
			throw new ReglaNegocioException("El mínimo de peso del servicio \"" + servicio.nombre()
					+ "\" no puede ser negativo.");
		}
		if (servicio.minimoCentavos() < 0) {
			throw new ReglaNegocioException("El mínimo de cobro del servicio \"" + servicio.nombre()
					+ "\" no puede ser negativo.");
		}
		if (linea.cantidad() <= 0) {
			throw new ReglaNegocioException(
					"La cantidad de la línea " + posicion + " debe ser mayor que cero.");
		}
		if (linea.multiplicador() <= 0) {
			throw new ReglaNegocioException(
					"El multiplicador de la línea " + posicion + " debe ser mayor que cero.");
		}
		if (linea.montoCentavos() < 0) {
			throw new ReglaNegocioException("El monto capturado no puede ser negativo.");
		}
		validarVariante(linea);

		// Un tipo no disponible no se factura en Fase 1 (spec §7.1.1): se
		// rechaza antes de la rama de tramos, para que un tipo no disponible
		// que traiga tabla nunca llegue a calcular dinero.
		if (!servicio.tipo().disponible()) {
			throw new ReglaNegocioException(motivoNoDisponible(servicio));
		}

		if (esDeTramos(servicio)) {
			// El precio lo pone la tabla; la variante solo aporta unidades.
			requerirVariante(linea);
			if (!linea.peso().esCero()) {
				throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
						+ "\" se cobra por tramos: el peso debe ser cero.");
			}
			return;
		}
		switch (servicio.tipo()) {
			case POR_KG -> {
				requerirVariante(linea);
				// Spec §7.1: en POR_KG manda el peso y la cantidad es 1; una
				// cantidad distinta multiplicaría la comisión por kilos.
				if (linea.cantidad() != 1) {
					throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
							+ "\" se cobra por kilo: la cantidad debe ser 1.");
				}
				// Secado «por pesar en seco» (ADR-056): sin peso espera la
				// báscula; con peso capturado la línea es normal y cae en la
				// regla de siempre.
				if (linea.peso().gramos() <= 0 && !linea.pendiente()) {
					throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
							+ "\" requiere un peso mayor que cero.");
				}
			}
			case POR_TAMANO, POR_PIEZA, POR_PIEZA_GRANDE -> {
				requerirVariante(linea);
				if (!linea.peso().esCero()) {
					throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
							+ "\" se cobra por pieza: el peso debe ser cero.");
				}
			}
			case PRECIO_VARIABLE -> {
				if (linea.cantidad() != 1) {
					throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
							+ "\" se cobra una sola vez: la cantidad debe ser 1.");
				}
				if (linea.montoCentavos() <= 0) {
					throw new ReglaNegocioException("El monto capturado del servicio \""
							+ servicio.nombre() + "\" debe ser mayor que cero.");
				}
				if (!linea.peso().esCero()) {
					throw new ReglaNegocioException("El servicio \"" + servicio.nombre()
							+ "\" se cobra por monto: el peso debe ser cero.");
				}
			}
			// POR_ARTICULO y DOMICILIO_KM no son seleccionables en Fase 1 y
			// se rechazan al calcular, con el motivo del tipo (spec §7.1.1).
		}
	}

	/**
	 * La variante del snapshot, cuando existe, debe pertenecer al servicio,
	 * estar activa y no traer precios negativos (spec §7.1.1).
	 */
	private static void validarVariante(LineaOrden linea) {
		VarianteServicio variante = linea.variante();
		if (variante == null) {
			return;
		}
		Servicio servicio = linea.servicio();
		if (variante.servicioId() != servicio.id()) {
			throw new ReglaNegocioException("La variante \"" + variante.nombre()
					+ "\" no pertenece al servicio \"" + servicio.nombre() + "\".");
		}
		if (!variante.activo()) {
			throw new ReglaNegocioException("La variante \"" + variante.nombre() + "\" de \""
					+ servicio.nombre() + "\" está desactivada.");
		}
		if (variante.precioCentavos() < 0) {
			throw new ReglaNegocioException(
					"El precio de la variante \"" + variante.nombre() + "\" no puede ser negativo.");
		}
		if (variante.precioComisionCentavos() != null
				&& variante.precioComisionCentavos() < 0) {
			throw new ReglaNegocioException("La comisión de la variante \"" + variante.nombre()
					+ "\" no puede ser negativa.");
		}
	}

	/** Todo tipo cobrado por precio necesita su variante (spec §7.1). */
	private static void requerirVariante(LineaOrden linea) {
		if (linea.variante() == null) {
			throw new ReglaNegocioException("El servicio \"" + linea.servicio().nombre()
					+ "\" requiere elegir una variante.");
		}
	}

}
