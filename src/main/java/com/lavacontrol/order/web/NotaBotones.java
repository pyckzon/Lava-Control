package com.lavacontrol.order.web;

import com.lavacontrol.catalogo.CalculadoraTramo;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.order.LineaCalculada;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.OrdenCalculada;
import com.lavacontrol.order.OrdenItem;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.web.Captura;
import com.lavacontrol.shared.web.Formato;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * La nota v2 por <strong>botones</strong> (ADR-055): la matriz precargada
 * desaparece y la nota es <strong>estado del formulario</strong> —cada fila
 * viaja como campos de su propia fila (visibles editables + ocultos de
 * servicio y variante)—. Esta capa decide cómo se lee cada celda, qué
 * descripción se pinta y qué avisos agrega; las reglas de la orden siguen
 * siendo de {@code OrdenService} y {@code CalculadoraOrden}.
 *
 * <p>Filas: las que trae el envío, en orden ({@link #dePosteado}), o las
 * persistidas al abrir la edición ({@link #deItems}). Una fila vacía o en
 * cero no produce línea (spec §7: la orden necesita al menos una con
 * importe). Los extras de la nota —etiqueta «Carga N» por fila por kilo,
 * aviso de mínimo por línea y banner de tramos— se derivan aquí con el
 * catálogo y el cálculo vigentes.</p>
 */
public final class NotaBotones {

	private static final Formato FORMATO = new Formato();

	private static final String PESO_INVALIDO =
			"El peso debe ser un número positivo con hasta 3 decimales.";

	/** Una fila de la nota, con lo que se pinta y lo que se envía. */
	public record Fila(long servicioId, Long varianteId, TipoCalculo tipo, String servicio,
			String variante, String cantidad, String peso, String cargas, String monto,
			String descripcion, String precioUnitario, boolean pendiente,
			boolean admitePendiente) {

		/** Fila de precio variable: el monto se teclea en «P. Unit». */
		public boolean esCostura() {
			return tipo == TipoCalculo.PRECIO_VARIABLE;
		}

		/** Fila por kilo: el peso (y sus cargas) va en «Cant.». */
		public boolean esPorKilo() {
			return tipo == TipoCalculo.POR_KG;
		}

		/** Fila por pieza o tamaño: la cantidad entera va en «Cant.». */
		public boolean esPorPieza() {
			return tipo == TipoCalculo.POR_TAMANO || tipo == TipoCalculo.POR_PIEZA
					|| tipo == TipoCalculo.POR_PIEZA_GRANDE;
		}

		/**
		 * Secado «por pesar en seco» efectivo (ADR-056): la marca puesta en
		 * un servicio que la admite y sin kilos capturados. Con kilos la
		 * línea vuelve a ser normal.
		 */
		public boolean porPesar() {
			return pendiente && admitePendiente && Captura.aGramos(peso).valor() <= 0;
		}

	}

	/**
	 * La nota ya armada: filas para pintar, las líneas activas ya convertidas
	 * (con su fila de origen para el importe), los errores por celda y la
	 * etiqueta «Carga N» de cada fila por kilo ({@code null} en las demás).
	 */
	public record Nota(List<Fila> filas, List<LineaSolicitada> lineas, List<Integer> activas,
			Map<String, String> errores, List<String> etiquetas) {
	}

	private final Map<Long, Servicio> indice;

	public NotaBotones(List<Servicio> catalogo) {
		Map<Long, Servicio> idx = new LinkedHashMap<>();
		for (Servicio servicio : catalogo) {
			idx.put(servicio.id(), servicio);
		}
		this.indice = idx;
	}

	// ------------------------------------------------------------ estructura

	/**
	 * Las filas del formulario, en el orden en que llegan: la nota es estado
	 * del navegador y el servidor solo la vuelve a leer, convertir y
	 * pintar (captura y edición, ADR-055).
	 */
	public Nota dePosteado(List<FormularioLinea> posteado) {
		List<Fila> filas = new ArrayList<>();
		Map<String, String> errores = new LinkedHashMap<>();
		for (FormularioLinea fila : posteado) {
			Fila pintada = desdePosteada(fila, errores, filas.size());
			if (pintada != null) {
				filas.add(pintada);
			}
		}
		return construir(filas, errores);
	}

	/**
	 * Las filas precargadas desde el snapshot persistido, para abrir la
	 * edición con la nota, sus importes y su total tal como se guardaron.
	 */
	public Nota deItems(List<OrdenItem> items) {
		List<Fila> filas = new ArrayList<>();
		for (OrdenItem item : items) {
			Servicio servicio = indice.get(item.servicioId());
			if (servicio == null) {
				// Imposible en el dominio: los servicios no se borran (ADR-046).
				continue;
			}
			VarianteServicio variante = varianteDe(servicio, item.varianteId());
			filas.add(precargada(servicio, variante, item));
		}
		return construir(filas, new LinkedHashMap<>());
	}

	// ------------------------------------------------------------- extras

	/**
	 * Índices de fila con secado «por pesar en seco» (ADR-056): la nota los
	 * pinta con «Por pesar» en el importe en vez de un $0.00 engañoso.
	 */
	public Set<Integer> porPesar(Nota nota) {
		Set<Integer> indices = new HashSet<>();
		for (int i = 0; i < nota.filas().size(); i++) {
			if (nota.filas().get(i).porPesar()) {
				indices.add(i);
			}
		}
		return indices;
	}

	/**
	 * Aviso de mínimo por fila activa, contra el cálculo vigente: en
	 * {@code POR_KG} con mínimo de peso, cuando el facturable supera lo
	 * capturado; con mínimo de cobro (secado), cuando el bruto sin mínimo
	 * queda por debajo. Solo lectura: el cobro lo decide
	 * {@code CalculadoraOrden}.
	 */
	public Map<Integer, String> avisos(Nota nota, OrdenCalculada calculada) {
		Map<Integer, String> avisos = new LinkedHashMap<>();
		for (int posicion = 0; posicion < nota.activas().size(); posicion++) {
			int indiceFila = nota.activas().get(posicion);
			Fila fila = nota.filas().get(indiceFila);
			if (!fila.esPorKilo()) {
				continue;
			}
			Servicio servicio = indice.get(fila.servicioId());
			if (servicio == null) {
				continue;
			}
			LineaSolicitada linea = nota.lineas().get(posicion);
			if (linea.pendiente() && linea.pesoGramos() == 0) {
				// Secado por pesar en seco (ADR-056): sin kilos no hay
				// mínimo que avisar; el aviso llega al capturarlos.
				continue;
			}
			LineaCalculada calculadaLinea = calculada.lineas().get(posicion);
			if (servicio.minimoGramos() > 0
					&& calculadaLinea.pesoFacturable().gramos() > linea.pesoGramos()) {
				avisos.put(indiceFila,
						"Se cobra el mínimo de " + FORMATO.kilogramos(servicio.minimoGramos()));
			}
			else if (servicio.minimoCentavos() > 0 && !servicio.tramos().isEmpty()) {
				// Un servicio con tramos no tiene mínimo por línea: su precio
				// lo pone la tabla (ADR-049).
				continue;
			}
			else if (servicio.minimoCentavos() > 0) {
				VarianteServicio variante = varianteDe(servicio, linea.varianteId());
				long bruto = variante == null ? 0 : Dinero.redondearMitadArriba(
						Math.multiplyExact(variante.precioCentavos(), linea.pesoGramos()),
						1000);
				if (bruto < servicio.minimoCentavos()) {
					avisos.put(indiceFila, "Se cobra el mínimo de "
							+ FORMATO.pesos(servicio.minimoCentavos()));
				}
			}
		}
		return avisos;
	}

	/**
	 * Banner de tramos de las líneas activas (ADR-055): «llevas X unidades =
	 * $Y» por servicio con tabla. El planchado especial <strong>no</strong>
	 * cuenta para el tramo (V7) y sigue en su propia fila.
	 */
	public String bannerTramo(List<LineaSolicitada> lineas) {
		Map<Long, Integer> unidadesPorServicio = new LinkedHashMap<>();
		for (LineaSolicitada linea : lineas) {
			Servicio servicio = indice.get(linea.servicioId());
			if (servicio == null || servicio.tramos().isEmpty()) {
				continue;
			}
			VarianteServicio variante = varianteDe(servicio, linea.varianteId());
			if (variante == null) {
				continue;
			}
			unidadesPorServicio.merge(servicio.id(),
					Math.multiplyExact(linea.cantidad(), variante.unidadesTramo()),
					Integer::sum);
		}
		if (unidadesPorServicio.isEmpty()) {
			return null;
		}
		List<String> partes = new ArrayList<>();
		for (Map.Entry<Long, Integer> entrada : unidadesPorServicio.entrySet()) {
			Servicio servicio = indice.get(entrada.getKey());
			int unidades = entrada.getValue();
			long precio = CalculadoraTramo.subtotal(unidades, servicio.tramos());
			partes.add("Llevas " + unidades + " unidades = " + FORMATO.pesos(precio));
		}
		return String.join(" · ", partes);
	}

	// ------------------------------------------------------------- construcción

	private Nota construir(List<Fila> filas, Map<String, String> errores) {
		List<LineaSolicitada> lineas = new ArrayList<>();
		List<Integer> activas = new ArrayList<>();
		for (int i = 0; i < filas.size(); i++) {
			LineaSolicitada linea = aLinea(filas.get(i), i, errores);
			if (linea != null) {
				lineas.add(linea);
				activas.add(i);
			}
		}
		return new Nota(filas, lineas, activas, errores, etiquetas(filas));
	}

	/** «Carga 1», «Carga 2»… por fila por kilo; «Por pesar» en el secado
	 * pendiente (ADR-056), que sigue contando su lugar para no renumerar
	 * las demás. */
	private static List<String> etiquetas(List<Fila> filas) {
		List<String> etiquetas = new ArrayList<>(filas.size());
		int cargas = 0;
		for (Fila fila : filas) {
			if (!fila.esPorKilo()) {
				etiquetas.add(null);
				continue;
			}
			cargas++;
			etiquetas.add(fila.porPesar() ? "Por pesar" : "Carga " + cargas);
		}
		return etiquetas;
	}

	// --------------------------------------------------------------- filas

	/** La fila precargada desde el snapshot persistido de la orden. */
	private Fila precargada(Servicio servicio, VarianteServicio variante, OrdenItem item) {
		boolean porKilo = servicio.tipo() == TipoCalculo.POR_KG;
		boolean costura = servicio.tipo() == TipoCalculo.PRECIO_VARIABLE;
		// El secado con peso 0 quedó guardado como pendiente (ADR-056): la
		// marca se reconstruye del propio snapshot.
		boolean pendiente = admitePendiente(servicio) && item.peso().esCero();
		String cantidad = String.valueOf(item.cantidad());
		String peso = porKilo && !pendiente ? FORMATO.kilos(item.peso().gramos()) : "";
		String cargas = porKilo ? String.valueOf(item.cargas()) : "";
		String monto = costura ? FORMATO.monto(item.precioUnitario().centavos()) : "";
		return new Fila(servicio.id(), item.varianteId(), servicio.tipo(), servicio.nombre(),
				variante == null ? "" : variante.nombre(), cantidad, peso, cargas, monto,
				descripcionDe(servicio, variante, cantidad, peso,
						costura ? item.descripcion() : null, pendiente),
				precioUnitario(servicio, variante), pendiente, admitePendiente(servicio));
	}

	/** ¿Este servicio admite la marca «Aún no lo peso»? (ADR-056: solo SECADO). */
	private static boolean admitePendiente(Servicio servicio) {
		return "SECADO".equals(servicio.codigo());
	}

	/**
	 * La fila que pide el navegador: la identidad y los valores salen del
	 * envío y el servicio se vuelve a resolver del catálogo. Si el servicio no
	 * existe se anota en el resumen (los servicios no se borran, ADR-046).
	 */
	private Fila desdePosteada(FormularioLinea posteada, Map<String, String> errores,
			int indiceDeFila) {
		Long servicioId = enteroLargo(posteada.getServicioId());
		if (servicioId == null) {
			if (tieneContenido(posteada)) {
				errores.put("lineas", "La fila " + (indiceDeFila + 1)
						+ " debe indicar un servicio.");
			}
			return null;
		}
		Servicio servicio = indice.get(servicioId);
		if (servicio == null) {
			errores.put("lineas", "Servicio no encontrado.");
			return null;
		}
		Long varianteId = enteroLargo(posteada.getVarianteId());
		VarianteServicio variante = varianteDe(servicio, varianteId);
		String cantidad = texto(posteada.getCantidad());
		String peso = texto(posteada.getPesoGramos());
		String monto = texto(posteada.getMontoCentavos());
		// La marca viaja cruda en la fila: si viene en un servicio que no la
		// admite, el dominio la rechaza al calcular (ADR-056).
		boolean pendiente = posteada.isPendiente();
		String descripcion = servicio.tipo() == TipoCalculo.PRECIO_VARIABLE
				? recortar(posteada.getDescripcion())
				: descripcionDe(servicio, variante, cantidad, peso, null, pendiente);
		return new Fila(servicioId, varianteId, servicio.tipo(),
				servicio.nombre(), variante == null ? "" : variante.nombre(), cantidad, peso,
				texto(posteada.getCargas()), monto, descripcion,
				precioUnitario(servicio, variante), pendiente, admitePendiente(servicio));
	}

	/** ¿La fila trae algo capturado aunque no traiga servicio? */
	private static boolean tieneContenido(FormularioLinea posteada) {
		return !texto(posteada.getCantidad()).isEmpty()
				|| !texto(posteada.getPesoGramos()).isEmpty()
				|| !texto(posteada.getCargas()).isEmpty()
				|| !texto(posteada.getMontoCentavos()).isEmpty()
				|| !recortar(posteada.getDescripcion()).isEmpty();
	}

	/**
	 * La descripción que se pinta <strong>y</strong> se guarda: la de precio
	 * variable la escribe la operadora; las demás se componen con el servicio,
	 * la variante y la cantidad o el peso capturados (mismo texto que siempre,
	 * para que las órdenes guardadas sigan leyéndose igual). El secado
	 * pendiente lleva su marca «(por pesar en seco)» (ADR-056).
	 */
	private String descripcionDe(Servicio servicio, VarianteServicio variante, String cantidad,
			String peso, String descripcionDePrecioVariable, boolean pendiente) {
		if (servicio.tipo() == TipoCalculo.PRECIO_VARIABLE) {
			return descripcionDePrecioVariable == null ? "" : descripcionDePrecioVariable;
		}
		if (servicio.tipo() == TipoCalculo.POR_KG) {
			Captura.Resultado capturado = Captura.aGramos(peso);
			if (pendiente && admitePendiente(servicio) && capturado.valor() <= 0) {
				return servicio.nombre() + " (por pesar en seco)";
			}
			return capturado.valor() > 0
					? servicio.nombre() + " " + FORMATO.kilogramos(capturado.valor())
					: servicio.nombre();
		}
		String base = descripcionBase(servicio, variante);
		int piezas = entero(cantidad);
		return piezas > 0 ? base + " x " + piezas : base;
	}

	private static String descripcionBase(Servicio servicio, VarianteServicio variante) {
		return variante == null ? servicio.nombre()
				: servicio.nombre() + " " + variante.nombre();
	}

	/** Texto de la columna «P. Unit»: el precio del catálogo o su motivo. */
	private static String precioUnitario(Servicio servicio, VarianteServicio variante) {
		if (servicio.tipo() == TipoCalculo.PRECIO_VARIABLE) {
			return "A convenir";
		}
		if (!servicio.tramos().isEmpty()) {
			return "Por tramo";
		}
		if (variante == null) {
			return "—";
		}
		return FORMATO.pesos(variante.precioCentavos())
				+ (servicio.tipo() == TipoCalculo.POR_KG ? "/kg" : "");
	}

	// ------------------------------------------------------------ conversión

	/**
	 * La fila como línea de la orden: convierte kilos, cantidades y montos y
	 * anota el error junto a la celda que lo provocó. Una fila vacía o en cero
	 * no produce línea (no cuenta para el total ni para el guardado).
	 */
	private LineaSolicitada aLinea(Fila fila, int indiceDeFila, Map<String, String> errores) {
		if (fila.esCostura()) {
			return precioVariable(fila, indiceDeFila, errores);
		}
		if (fila.esPorKilo()) {
			return porKilo(fila, indiceDeFila, errores);
		}
		return porPieza(fila, indiceDeFila, errores);
	}

	private LineaSolicitada precioVariable(Fila fila, int indiceDeFila,
			Map<String, String> errores) {
		String montoTexto = fila.monto();
		String descripcion = recortar(fila.descripcion());
		if (montoTexto.isBlank() && descripcion.isEmpty()) {
			return null;
		}
		Captura.Resultado capturado = Captura.aCentavos(montoTexto);
		String claveMonto = clave(indiceDeFila, "montoCentavos");
		String error = switch (capturado.fallo()) {
			case SIN_DATO -> "Escriba el monto del servicio.";
			case NO_NUMERICO -> "El monto debe ser un número.";
			case DECIMALES -> "El monto admite como máximo 2 decimales.";
			case NEGATIVO -> "El monto no puede ser negativo.";
			case RANGO -> "El monto está fuera de rango.";
			case NINGUNO -> null;
		};
		if (error != null) {
			errores.put(claveMonto, error);
			return null;
		}
		if (capturado.valor() <= 0) {
			errores.put(claveMonto, "Escriba el monto del servicio.");
			return null;
		}
		if (descripcion.isEmpty()) {
			errores.put(clave(indiceDeFila, "descripcion"),
					"Escriba la descripción del servicio.");
			return null;
		}
		return new LineaSolicitada(fila.servicioId(), fila.varianteId(), 1, 0, 1, descripcion,
				null, capturado.valor(), fila.pendiente());
	}

	private LineaSolicitada porKilo(Fila fila, int indiceDeFila, Map<String, String> errores) {
		Captura.Resultado capturado = Captura.aGramos(fila.peso());
		String clavePeso = clave(indiceDeFila, "pesoGramos");
		String error = switch (capturado.fallo()) {
			case SIN_DATO -> null;
			case NO_NUMERICO -> "El peso debe ser un número.";
			case DECIMALES, NEGATIVO, RANGO -> PESO_INVALIDO;
			case NINGUNO -> null;
		};
		if (error != null) {
			errores.put(clavePeso, error);
			return null;
		}
		boolean sinPeso = capturado.valor() <= 0;
		// Una fila por kilo vacía no produce línea; el secado marcado
		// «Aún no lo peso» sí, con peso 0 (ADR-056). La marca en un servicio
		// que no la admite también llega, para que la rechace el dominio.
		if (sinPeso && !fila.pendiente()) {
			return null;
		}
		Integer cargas = cargas(fila.cargas(), indiceDeFila, errores);
		if (cargas == null) {
			return null;
		}
		return new LineaSolicitada(fila.servicioId(), fila.varianteId(), 1,
				sinPeso ? 0 : capturado.valor(), cargas, fila.descripcion(), null, 0,
				fila.pendiente());
	}

	private LineaSolicitada porPieza(Fila fila, int indiceDeFila, Map<String, String> errores) {
		String texto = fila.cantidad();
		if (texto == null || texto.isBlank()) {
			return null;
		}
		int cantidad;
		try {
			cantidad = Integer.parseInt(texto.trim());
		}
		catch (NumberFormatException ex) {
			errores.put(clave(indiceDeFila, "cantidad"),
					"La cantidad debe ser un número entero.");
			return null;
		}
		if (cantidad <= 0) {
			return null;
		}
		Integer cargas = cargas(fila.cargas(), indiceDeFila, errores);
		if (cargas == null) {
			return null;
		}
		return new LineaSolicitada(fila.servicioId(), fila.varianteId(), cantidad, 0, cargas,
				fila.descripcion(), null, 0, fila.pendiente());
	}

	/** Cargas: vacío = 1 (el campo siempre trae valor); fuera de rango, error. */
	private static Integer cargas(String texto, int indiceDeFila, Map<String, String> errores) {
		if (texto == null || texto.isBlank()) {
			return 1;
		}
		try {
			int valor = Integer.parseInt(texto.trim());
			if (valor <= 0) {
				errores.put(clave(indiceDeFila, "cargas"),
						"Las cargas deben ser mayores que cero.");
				return null;
			}
			return valor;
		}
		catch (NumberFormatException ex) {
			errores.put(clave(indiceDeFila, "cargas"),
					"Las cargas deben ser un número entero.");
			return null;
		}
	}

	/** Clave de error de una celda: coincide con el nombre del campo. */
	private static String clave(int indiceDeFila, String campo) {
		return "lineas[" + indiceDeFila + "]." + campo;
	}

	// --------------------------------------------------------------- apoyo

	/**
	 * La variante de una fila solo se busca dentro del servicio de esa fila
	 * (L2): un identificador de variante de otro servicio no pertenece a la
	 * línea y se resuelve como ausente.
	 */
	private static VarianteServicio varianteDe(Servicio servicio, Long varianteId) {
		if (varianteId == null) {
			return null;
		}
		for (VarianteServicio variante : servicio.variantes()) {
			if (variante.id() == varianteId) {
				return variante;
			}
		}
		return null;
	}

	private static String texto(String valor) {
		return valor == null ? "" : valor.trim();
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	private static int entero(String texto) {
		if (texto == null || texto.isBlank()) {
			return 0;
		}
		try {
			return Integer.parseInt(texto.trim());
		}
		catch (NumberFormatException ex) {
			return 0;
		}
	}

	/** Identificador numérico del envío; vacío o ilegible = sin identificar. */
	private static Long enteroLargo(String texto) {
		if (texto == null || texto.isBlank()) {
			return null;
		}
		try {
			return Long.parseLong(texto.trim());
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

}
