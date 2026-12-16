package com.lavacontrol.ticket;

import com.lavacontrol.shared.web.Formato;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Renderizador de texto puro para el ticket (spec §11.2): sin I/O y sin
 * dependencias de impresión —los tres adaptadores reutilizan sus líneas tal
 * cual—. El ancho lo gobierna {@code lava.print.columns} (48 por defecto,
 * ADR-050): nada de 32 ni 48 escritos en el código.
 *
 * <ul>
 *   <li>Importes alineados a la derecha; cantidad a la derecha; la
 *       descripción usa el ancho restante y se trunca con {@code ...} ASCII
 *       —U+2026 no está en CP850/WinAnsi— sin desalinear la fila.</li>
 *   <li>Normaliza a NFC y sustituye por {@code ?} lo no representable en
 *       CP858 ({@code CharsetEncoder.canEncode}), que es la tabla 19 de la
 *       impresora (§11.2 y §14.1).</li>
 *   <li>{@code CANASTA} no imprime ningún importe; el folio de las tres
 *       copias sale como línea <em>destacada</em>
 *       para que el adaptador ESC/POS lo ponga a doble ancho y doble alto
 *       (24 columnas efectivas) y el PDF lo centre más grande.</li>
 * </ul>
 */
public final class TicketRenderer {

	/** CP858 (tabla 19): cubre ñ, acentos, ¿, ¡, º, ª y € (spec §11.2). */
	private static final Charset CP858 = Charset.forName("CP858");

	private static final String PUNTOS = "...";

	/** El separador del ticket: guiones, exacto al ancho de las columnas. */
	private static final String SEPARADOR = "-";

	/** Aviso de almacenamiento de la copia del cliente (ADR-062, verbatim). */
	// Guion ASCII (no el largo): el CP858 del papel no representa U+2013
	// y saldría como «?» (la spec §11.2 manda evitar no representables).
	private static final String AVISO_ALMACENAMIENTO_TITULO =
			"AVISO IMPORTANTE - RECOLECCIÓN DE PRENDAS";

	private static final String AVISO_ALMACENAMIENTO = String.join(" ",
			"Una vez notificado que su servicio está terminado y disponible para entrega,",
			"cuenta con un plazo de 15 días naturales para recoger sus prendas,",
			"contados a partir de la fecha de entrega pactada.",
			"Transcurrido dicho plazo, se aplicará un cargo por almacenamiento de $2.00",
			"por día natural, hasta que las prendas sean recogidas.",
			"Al solicitar nuestro servicio, usted reconoce haber sido informado de estas",
			"condiciones y acepta los cargos correspondientes.");

	/** Formato de los importes que llegan en centavos (el cargo de domicilio). */
	private static final Formato FORMATO = new Formato();

	/** Columnas mínimas para que quepan descripción, cantidad e importe. */
	private static final int MINIMO_COLUMNAS = 24;

	private final int columnas;

	public TicketRenderer(int columnas) {
		if (columnas < MINIMO_COLUMNAS) {
			throw new IllegalArgumentException("Las columnas del ticket deben ser al menos "
					+ MINIMO_COLUMNAS + ": " + columnas + ".");
		}
		this.columnas = columnas;
	}

	/** El ancho gobernado por {@code lava.print.columns}. */
	public int columnas() {
		return columnas;
	}

	/**
	 * Las líneas ya maquetadas, con su ancho definitivo. {@code destacada}
	 * marca el folio grande: su texto viene sin relleno y centrado por el
	 * adaptador (ESC/POS con doble tamaño, PDF con fuente mayor).
	 */
	public List<Linea> lineas(TicketDoc doc, TicketCopy copia) {
		Objects.requireNonNull(doc, "el documento no puede ser nulo");
		Objects.requireNonNull(copia, "la copia no puede ser nula");

		List<Linea> salida = new ArrayList<>();
		boolean canasta = copia == TicketCopy.CANASTA;
		boolean control = copia == TicketCopy.CONTROL;
		boolean cliente = copia == TicketCopy.CLIENTE;

		// Encabezado (spec §11.1/§11.2): CLIENTE lleva los datos de contacto
		// del negocio (nombre, dirección, teléfono y lema) como la nota
		// física; CONTROL conserva nombre y lema sin dirección ni teléfono
		// del negocio; CANASTA no lleva encabezado del negocio —su primer
		// elemento prominente es el folio—.
		if (!canasta) {
			agregarCentrada(salida, doc.negocio().nombre());
			if (cliente) {
				agregarCentrada(salida, doc.negocio().direccion());
				if (!vacio(doc.negocio().telefono())) {
					agregarCentrada(salida, "Tel. " + doc.negocio().telefono());
				}
			}
			if (!vacio(doc.negocio().lema())) {
				agregarCentrada(salida, '"' + doc.negocio().lema() + '"');
			}
			salida.add(linea(SEPARADOR.repeat(columnas)));
		}

		// Folio doble ancho en las tres copias (ADR-055): con su etiqueta
		// («Folio: …») para que se lea de inmediato; su texto viene sin
		// relleno y lo centra el adaptador. En la vista previa el folio es
		// el placeholder «SIN GUARDAR» y se lee «Folio: SIN GUARDAR».
		salida.add(new Linea(acortar(limpiar("Folio: " + doc.folio()), anchoDeFolio(true)),
				true));
		if (!vacio(doc.reimpresion())) {
			salida.add(linea(doc.reimpresion()));
		}
		if (!canasta) {
			salida.add(linea("Fecha: " + doc.fecha()));
			if (control) {
				salida.add(linea("Hora: " + doc.hora()));
			}
			if (!vacio(doc.fechaEntrega())) {
				salida.add(linea("Entrega: " + doc.fechaEntrega()));
			}
		}
		salida.add(linea("Cliente: " + doc.clienteNombre()));
		if (control) {
			// CONTROL con los datos completos del cliente (ADR-055).
			if (!vacio(doc.clienteDireccion())) {
				salida.add(linea("Domicilio: " + doc.clienteDireccion()));
			}
			if (!vacio(doc.clienteTelefono())) {
				salida.add(linea("Tel: " + doc.clienteTelefono()));
			}
		}
		salida.add(linea(SEPARADOR.repeat(columnas)));

		for (TicketDoc.Linea item : doc.lineas()) {
			salida.add(lineaServicio(item, canasta));
		}
		// Servicio a domicilio (ADR-055): renglón con su costo en CLIENTE y
		// CONTROL; en CANASTA solo el texto del servicio.
		if (doc.domicilioCentavos() > 0) {
			if (canasta) {
				salida.add(linea("Servicio a domicilio"));
			}
			else {
				salida.add(lineaServicio(
						new TicketDoc.Linea("Servicio a domicilio", null,
								FORMATO.pesos(doc.domicilioCentavos())),
						false));
			}
		}
		// Promoción de miércoles (Fase 2): renglón negativo para que las
		// líneas + domicilio − promoción cuadren con el TOTAL cobrado.
		if (!canasta && doc.ahorroPromocionCentavos() > 0) {
			salida.add(lineaServicio(
					new TicketDoc.Linea("Promoción miércoles", null,
							"-" + FORMATO.pesos(doc.ahorroPromocionCentavos())),
					false));
		}
		salida.add(linea(SEPARADOR.repeat(columnas)));

		if (!canasta) {
			salida.add(lineaTotal(doc.total()));
			salida.add(linea("IVA incluido 16%: " + doc.iva()));
			// Pago (Fase 2): anticipo y saldo solo si hay pago registrado;
			// con saldo 0 la copia se marca PAGADO.
			if (doc.anticipoCentavos() > 0) {
				salida.add(linea("Anticipo: " + FORMATO.pesos(doc.anticipoCentavos())));
				if (doc.saldoCentavos() > 0) {
					salida.add(linea("Pendiente de Pagar: "
							+ FORMATO.pesos(doc.saldoCentavos())));
				}
				else {
					salida.add(linea("Saldo: " + FORMATO.pesos(doc.saldoCentavos())));
					salida.add(linea("PAGADO"));
				}
			}
		}

		switch (copia) {
			// Aviso de almacenamiento solo en la copia del cliente (ADR-062).
			case CLIENTE -> {
				salida.add(linea(AVISO_ALMACENAMIENTO_TITULO));
				agregarEnvuelta(salida, AVISO_ALMACENAMIENTO);
			}
			case CONTROL -> agregarControl(salida, doc);
			// CANASTA: solo nombre, servicios sin precios y folio (ADR-055).
			case CANASTA -> {
			}
		}

		return conAnchoLimitado(salida);
	}

	/** El ticket completo como texto, para el adaptador falso y las pruebas. */
	public String texto(TicketDoc doc, TicketCopy copia) {
		return lineas(doc, copia).stream()
			.map(Linea::texto)
			.collect(Collectors.joining("\n"));
	}

	// ------------------------------------------------------------- maquetación

	/**
	 * Fila de servicio (spec §11.2): con cantidad, la retícula es
	 * descripción + espacio + cantidad (8) + espacio + importe (9) = 48;
	 * sin cantidad, la descripción crece hasta 38. Con {@code columnas}
	 * distintas el ancho disponible se recalcula, nunca se asume 48. Los
	 * segmentos llevan el cierre de cada columna para el PDF.
	 */
	private Linea lineaServicio(TicketDoc.Linea item, boolean canasta) {
		String descripcion = limpiar(item.descripcion());
		boolean conCantidad = item.conCantidad();
		String cantidad = conCantidad ? limpiar(item.cantidad()) : null;

		// CANASTA: servicios sin precios ni importes (spec §11.1).
		String importe = canasta ? "" : limpiar(item.subtotal());
		if (importe.isEmpty()) {
			if (conCantidad) {
				int columna = Math.max(8, cantidad.length());
				int disponible = Math.max(4, columnas - columna - 1);
				String desc = acortar(descripcion, disponible);
				return new Linea(rellenarDer(desc, disponible + 1) + rellenarIzq(cantidad, columna),
						false,
						List.of(new Linea.Segmento(desc, disponible),
								new Linea.Segmento(cantidad, columnas)));
			}
			return new Linea(acortar(descripcion, columnas), false);
		}

		int columnaImporte = Math.max(9, importe.length());
		int columnaCantidad = conCantidad ? Math.max(8, cantidad.length()) : 0;
		int disponible = Math.max(4,
				columnas - columnaImporte - (conCantidad ? columnaCantidad + 2 : 1));
		String desc = acortar(descripcion, disponible);
		String texto = rellenarDer(desc, disponible);
		List<Linea.Segmento> segmentos = new ArrayList<>();
		segmentos.add(new Linea.Segmento(desc, disponible));
		if (conCantidad) {
			texto += " " + rellenarIzq(cantidad, columnaCantidad);
			segmentos.add(new Linea.Segmento(cantidad,
					disponible + 1 + columnaCantidad));
		}
		texto += " " + rellenarIzq(importe, columnaImporte);
		segmentos.add(new Linea.Segmento(importe, columnas));
		return new Linea(texto, false, segmentos);
	}

	/** {@code Total} a la izquierda y el monto alineado a la derecha (§11.2). */
	private Linea lineaTotal(String total) {
		String monto = limpiar(total);
		int columna = Math.max(9, monto.length());
		int disponible = Math.max(4, columnas - columna);
		return new Linea(rellenarDer("Total", disponible) + rellenarIzq(monto, columna), false,
				List.of(new Linea.Segmento("Total", disponible),
						new Linea.Segmento(monto, columnas)));
	}

	/** Extras de {@code CONTROL}: operador, estado, notas y planchado (§11.1). */
	private void agregarControl(List<Linea> salida, TicketDoc doc) {
		if (!vacio(doc.operador())) {
			salida.add(linea("Operador: " + doc.operador()));
		}
		salida.add(linea("Estado: " + doc.estado()));
		if (!vacio(doc.notas())) {
			agregarEnvuelta(salida, "Notas: " + doc.notas());
		}
		if (doc.planchado() != null && doc.planchado().hay()) {
			TicketDoc.Planchado p = doc.planchado();
			salida.add(linea("Planchado: normal " + p.normal() + ", grande " + p.grande()
					+ ", especial " + p.especial()));
		}
	}

	/** Una línea de texto normal: saneada y nunca más ancha que el ticket. */
	private Linea linea(String texto) {
		return new Linea(acortar(limpiar(texto), columnas), false);
	}

	/** Texto centrado con espacios iniciales (sin cola: el papel no la ve). */
	private void agregarCentrada(List<Linea> salida, String texto) {
		String limpio = limpiar(texto);
		if (limpio.isEmpty()) {
			return;
		}
		String corto = acortar(limpio, columnas);
		int espacios = (columnas - corto.length()) / 2;
		salida.add(new Linea(" ".repeat(Math.max(0, espacios)) + corto, false));
	}

	/** Texto largo partido en palabras para no desbordar el ancho. */
	private void agregarEnvuelta(List<Linea> salida, String texto) {
		String limpio = limpiar(texto);
		StringBuilder actual = new StringBuilder();
		for (String palabra : limpio.split(" ")) {
			if (palabra.isEmpty()) {
				continue;
			}
			if (actual.isEmpty()) {
				actual.append(palabra);
			}
			else if (actual.length() + 1 + palabra.length() <= columnas) {
				actual.append(' ').append(palabra);
			}
			else {
				salida.add(new Linea(actual.toString(), false));
				actual.setLength(0);
				actual.append(palabra);
			}
		}
		if (!actual.isEmpty()) {
			salida.add(new Linea(actual.toString(), false));
		}
	}

	/** Última barrera: ninguna línea (ni siquiera una destacada) desborda. */
	private List<Linea> conAnchoLimitado(List<Linea> lineas) {
		List<Linea> limitadas = new ArrayList<>(lineas.size());
		for (Linea linea : lineas) {
			int ancho = linea.destacada() ? Math.max(1, columnas / 2) : columnas;
			// Las líneas con segmentos ya miden exactamente las columnas: sus
			// límites se conservan tal cual.
			limitadas.add(new Linea(acortar(linea.texto(), ancho), linea.destacada(),
					linea.segmentos()));
		}
		return List.copyOf(limitadas);
	}

	/** Ancho efectivo del folio doble: la mitad del ticket (24 con 48). */
	private int anchoDeFolio(boolean destacado) {
		return destacado ? Math.max(1, columnas / 2) : columnas;
	}

	// --------------------------------------------------------------- saneado

	/**
	 * NFC + sustitución por {@code ?} de lo no representable en CP858
	 * (spec §11.2): comillas curvas, guion largo, elipsis, viñetas y emoji no
	 * viajan al papel. Se valida por punto de código para que un emoji (par
	 * sustituto) no produzca dos signos.
	 */
	private static String limpiar(String texto) {
		if (texto == null || texto.isEmpty()) {
			return "";
		}
		String nfc = Normalizer.normalize(texto, Normalizer.Form.NFC);
		CharsetEncoder codificador = CP858.newEncoder();
		StringBuilder limpio = new StringBuilder(nfc.length());
		nfc.codePoints().forEach(punto -> {
			String caracter = new String(Character.toChars(punto));
			limpio.append(codificador.canEncode(caracter) ? caracter : '?');
		});
		return limpio.toString();
	}

	/** Trunca con {@code ...} ASCII (U+2026 no está en CP858 ni en WinAnsi). */
	private static String acortar(String texto, int maximo) {
		if (maximo <= 0) {
			return "";
		}
		if (texto.length() <= maximo) {
			return texto;
		}
		if (maximo <= PUNTOS.length()) {
			return texto.substring(0, maximo);
		}
		return texto.substring(0, maximo - PUNTOS.length()) + PUNTOS;
	}

	private static String rellenarIzq(String texto, int columna) {
		return texto.length() >= columna ? texto
				: " ".repeat(columna - texto.length()) + texto;
	}

	/** Rellena con espacios a la derecha hasta el ancho de la columna. */
	private static String rellenarDer(String texto, int columna) {
		return texto.length() >= columna ? texto : texto + " ".repeat(columna - texto.length());
	}

	private static boolean vacio(String texto) {
		return texto == null || texto.isBlank();
	}

	/**
	 * Línea ya maquetada. {@code destacada} marca el folio grande de
	 * {@code CONTROL} y {@code CANASTA} (plan §5.8 y spec §11.2);
	 * {@code segmentos} da los límites de columna para que el adaptador PDF
	 * alinee cada campo igual que el papel —la primera columna a la
	 * izquierda y las demás alineadas a la derecha en su celda—.
	 */
	public record Linea(String texto, boolean destacada, List<Segmento> segmentos) {

		public Linea {
			segmentos = segmentos == null ? List.of() : List.copyOf(segmentos);
		}

		/** Línea sin segmentos: se dibuja completa desde la izquierda. */
		public Linea(String texto, boolean destacada) {
			this(texto, destacada, List.of());
		}

		/** Un campo de la línea y la columna en la que termina (exclusiva). */
		public record Segmento(String texto, int columnaFin) {
		}

	}

}
