package com.lavacontrol.ticket;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Adaptador PDF (spec §11.3): un archivo por copia
 * {@code LAV-AAAA-000001-CLIENTE.pdf} en {@code lava.print.output-dir} —y
 * {@code …-CLIENTE-R2.pdf} en las reimpresiones, para nunca sobrescribir al
 * original—, con página del ancho de {@code lava.print.paper-width-mm} y alto
 * según el contenido. Respeta la misma retícula de columnas que la
 * impresora: cada campo termina en su columna —el importe pegado al margen
 * derecho— y <strong>el cuerpo es Courier (monoespaciada de verdad)</strong>:
 * su tamaño se deriva para que {@code columns} caracteres llenen exactamente
 * el área imprimible ({@code imprimibles / (columns × 0.6)}), con
 * interlineado proporcional (1.35×), que además acorta el ticket. El folio
 * destacado va en Courier-Bold a tamaño legible (≥14pt si cabe).
 *
 * <p>Courier con WinAnsi (spec §11.2): cubre ñ, acentos, ¿, ¡ y €, que es
 * exactamente lo que el renderizador deja pasar desde CP858. Los textos se
 * dibujan como corridas completas —no carácter por carácter— para que la
 * extracción devuelva las palabras y los importes enteros.</p>
 */
public class PdfTicketPrinter implements TicketPrinter {

	/** Puntos por milímetro: 72 pt = 1 in = 25.4 mm. */
	private static final float PT_POR_MM = 72f / 25.4f;

	/** 72 mm imprimibles sobre 80 mm de papel (spec §11.2). */
	private static final float IMPRIMIBLES_MM = 72f;

	private static final float MARGEN_LATERAL_MM = 4f;
	private static final float MARGEN_VERTICAL_MM = 8f;

	/** Ancho de cada carácter Courier en em (600/1000, monoespaciada). */
	private static final float ANCHO_CARACTER = 0.6f;

	/** Interlineado proporcional al cuerpo: más corto que el fijo anterior. */
	private static final float FACTOR_INTERLINEA = 1.35f;

	/** Alto en puntos de las barras del código de barras del folio. */
	private static final float ALTO_BARCODE = 30f;

	private final LavaPrintProperties propiedades;
	private final TicketRenderer renderizador;

	public PdfTicketPrinter(LavaPrintProperties propiedades, TicketRenderer renderizador) {
		this.propiedades = Objects.requireNonNull(propiedades,
				"la configuración no puede ser nula");
		this.renderizador = Objects.requireNonNull(renderizador,
				"el renderizador no puede ser nulo");
	}

	@Override
	public void print(TicketDoc doc, TicketCopy copy) throws TicketPrintException {
		Path archivo = Path.of(propiedades.outputDir(), nombreDe(doc, copy));
		try {
			Files.createDirectories(archivo.getParent());
			List<TicketRenderer.Linea> lineas = renderizador.lineas(doc, copy);
			float ancho = propiedades.paperWidthMm() * PT_POR_MM;
			float imprimibles = IMPRIMIBLES_MM * PT_POR_MM;
			float margenIzquierdo = MARGEN_LATERAL_MM * PT_POR_MM;
			float margenVertical = MARGEN_VERTICAL_MM * PT_POR_MM;
			float celda = imprimibles / renderizador.columnas();
			// Cuerpo monoespaciado de verdad: Courier mide 0.6em por carácter,
			// así que `columns` caracteres llenan exactamente el imprimible
			// (con Helvetica proporcional ocupaban ~la mitad del renglón).
			// El folio destacado (Courier-Bold) busca ≥14pt recortando solo
			// si excede el ancho imprimible.
			float tamano = imprimibles / (renderizador.columnas() * ANCHO_CARACTER);
			float altoLinea = FACTOR_INTERLINEA * tamano;
			PDType1Font fuente = new PDType1Font(Standard14Fonts.FontName.COURIER);
			PDType1Font fuenteDestacada = new PDType1Font(Standard14Fonts.FontName.COURIER_BOLD);
			float contenido = 0;
			for (TicketRenderer.Linea linea : lineas) {
				if (linea.destacada()) {
					// El glifo destacado asciende ~su tamaño sobre la línea
					// base: sin el hueco previo se encabalga con la línea
					// anterior (se veía tachado por el separador). Bajo el
					// folio va el código de barras Code128 del mismo folio.
					float tam = tamanoDestacado(fuenteDestacada, linea.texto(), imprimibles);
					contenido += Math.max(altoLinea, tam) + (tam - altoLinea)
							+ ALTO_BARCODE;
				}
				else {
					contenido += altoLinea;
				}
			}
			float alto = Math.max(margenVertical * 2 + contenido, 40f * PT_POR_MM);

			try (PDDocument pdf = new PDDocument()) {
				PDPage pagina = new PDPage(new PDRectangle(ancho, alto));
				pdf.addPage(pagina);
				try (PDPageContentStream cs = new PDPageContentStream(pdf, pagina)) {
					dibujar(cs, fuente, fuenteDestacada, lineas, imprimibles, margenIzquierdo,
							margenVertical, alto, celda, tamano, altoLinea);
				}
				pdf.save(archivo.toFile());
			}
		}
		catch (IOException | IllegalArgumentException ex) {
			throw new TicketPrintException(
					"No se pudo escribir el PDF " + archivo.getFileName() + ".", ex);
		}
	}

	/**
	 * Nombre del archivo: folio saneado (nada de {@code /}, {@code \} ni
	 * {@code ..}, que saldrían de la carpeta), copia y, en reimpresiones,
	 * el sufijo {@code -Rn} para no pisar al original (LOW-7).
	 */
	static String nombreDe(TicketDoc doc, TicketCopy copy) throws TicketPrintException {
		String folio = doc.folio();
		if (folio.contains("/") || folio.contains("\\") || folio.contains("..")) {
			throw new TicketPrintException("Folio inválido para nombrar el PDF: " + folio);
		}
		String reimpresion = doc.numeroReimpresion() > 0
				? "-R" + doc.numeroReimpresion() : "";
		return folio + "-" + copy.name() + reimpresion + ".pdf";
	}

	/**
	 * Recorre las líneas del ticket sobre la retícula de {@code columns}: la
	 * primera columna de cada línea va a la izquierda, las demás terminan en
	 * su celda —así el importe queda alineado al margen derecho—, el folio
	 * destacado se centra al doble de tamaño y las líneas centradas del
	 * encabezado recuperan su centro midiendo el texto.
	 */
	/**
	 * Tamaño del folio destacado: 18pt si cabe en el área imprimible
	 * (recortando proporcionalmente solo si excede), nunca menor que el
	 * doble de la celda —el antiguo tamaño absoluto (~8.5pt a 48 columnas)
	 * era ilegible en papel de 80 mm.
	 */
	static float tamanoDestacado(PDType1Font fuente, String texto, float imprimibles)
			throws IOException {
		float ideal = 18f;
		float anchoIdeal = fuente.getStringWidth(texto) / 1000f * ideal;
		return anchoIdeal <= imprimibles ? ideal : ideal * imprimibles / anchoIdeal;
	}

	private static void dibujar(PDPageContentStream cs, PDType1Font fuente,
			PDType1Font fuenteDestacada, List<TicketRenderer.Linea> lineas, float imprimibles,
			float margenIzquierdo, float margenVertical, float alto, float celda,
			float tamano, float altoLinea) throws IOException {
		float y = alto - margenVertical;
		for (TicketRenderer.Linea linea : lineas) {
			float paso = altoLinea;
			if (linea.destacada()) {
				float tamanoDestacado = tamanoDestacado(fuenteDestacada, linea.texto(),
						imprimibles);
				// Hueco previo para que el glifo grande no se encabalge con
				// la línea anterior; bajo el folio, su código de barras.
				y -= Math.max(0, tamanoDestacado - altoLinea);
				centrado(cs, fuenteDestacada, linea.texto(), imprimibles, margenIzquierdo, y,
						tamanoDestacado);
				dibujarBarcode(cs, sinEtiqueta(linea.texto()), imprimibles, margenIzquierdo,
						y - ALTO_BARCODE - 2f);
				paso = Math.max(altoLinea, tamanoDestacado) + ALTO_BARCODE;
			}
			else if (!linea.segmentos().isEmpty()) {
				segmentos(cs, fuente, linea.segmentos(), imprimibles, margenIzquierdo, y, celda,
						tamano);
			}
			else if (linea.texto().startsWith(" ")) {
				// El renderizador centró la línea con espacios: en el papel la
				// celda manda, aquí se centra midiendo el texto.
				centrado(cs, fuente, linea.texto().stripLeading(), imprimibles, margenIzquierdo,
						y, tamano);
			}
			else {
				cs.beginText();
				cs.setFont(fuente, tamano);
				cs.newLineAtOffset(margenIzquierdo, y);
				cs.showText(linea.texto());
				cs.endText();
			}
			y -= paso;
		}
	}

	/** Dibuja los segmentos: el primero a la izquierda, el resto a la derecha. */
	private static void segmentos(PDPageContentStream cs, PDType1Font fuente,
			List<TicketRenderer.Linea.Segmento> segmentos, float imprimibles,
			float margenIzquierdo, float y, float celda, float tamano) throws IOException {
		boolean primera = true;
		for (TicketRenderer.Linea.Segmento segmento : segmentos) {
			if (segmento.texto().isEmpty()) {
				continue;
			}
			float ancho = fuente.getStringWidth(segmento.texto()) / 1000f * tamano;
			float x = primera ? margenIzquierdo
					: margenIzquierdo + segmento.columnaFin() * celda - ancho;
			cs.beginText();
			cs.setFont(fuente, tamano);
			cs.newLineAtOffset(Math.max(margenIzquierdo, x), y);
			cs.showText(segmento.texto());
			cs.endText();
			primera = false;
		}
	}

	/** El contenido del barcode: el folio sin la etiqueta «Folio: ». */
	static String sinEtiqueta(String textoDestacado) {
		return textoDestacado.startsWith("Folio: ")
				? textoDestacado.substring("Folio: ".length()) : textoDestacado;
	}

	/**
	 * Dibuja el código de barras Code128 del folio como rectángulos desde
	 * su {@code BitMatrix} (ZXing), centrado y sin exceder el área
	 * imprimible: el módulo se encoge solo si el código no cabe.
	 */
	private static void dibujarBarcode(PDPageContentStream cs, String contenido,
			float imprimibles, float margenIzquierdo, float yInferior) throws IOException {
		com.google.zxing.common.BitMatrix matriz = new com.google.zxing.oned.Code128Writer()
			.encode(contenido, com.google.zxing.BarcodeFormat.CODE_128, 0, 0);
		int modulos = matriz.getWidth();
		float modulo = Math.min(2.2f, imprimibles / modulos);
		float anchoTotal = modulos * modulo;
		float x0 = margenIzquierdo + Math.max(0f, (imprimibles - anchoTotal) / 2f);
		cs.setNonStrokingColor(0f, 0f, 0f);
		for (int col = 0; col < modulos; col++) {
			if (matriz.get(col, 0)) {
				float x = x0 + col * modulo;
				cs.addRect(x, yInferior, modulo, ALTO_BARCODE);
			}
		}
		cs.fill();
	}

	/** Texto centrado en el área imprimible con el tamaño indicado. */
	private static void centrado(PDPageContentStream cs, PDType1Font fuente, String texto,
			float imprimibles, float margenIzquierdo, float y, float tamano) throws IOException {
		float ancho = fuente.getStringWidth(texto) / 1000f * tamano;
		float x = margenIzquierdo + Math.max(0f, (imprimibles - ancho) / 2f);
		cs.beginText();
		cs.setFont(fuente, tamano);
		cs.newLineAtOffset(x, y);
		cs.showText(texto);
		cs.endText();
	}

}
