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
 * derecho— y <strong>el tamaño de fuente se deriva del ancho de celda</strong>
 * ({@code imprimibles/columns}), de modo que cualquier línea de
 * {@code columns} caracteres cabe en los 72 mm imprimibles con cualquier
 * configuración (revisión M-3).
 *
 * <p>Helvetica con WinAnsi (spec §11.2): cubre ñ, acentos, ¿, ¡ y €, que es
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

	/** Interlínea fija en puntos; la altura del texto la gobierna la celda. */
	private static final float ALTO_LINEA = 11f;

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
			// M-3: el tamaño sale de la celda, no de una constante; con una
			// línea de `columns` caracteres (cada glyph ≤ 1 em) siempre cabe.
			float tamano = celda;
			float tamanoDestacado = 2 * celda;
			float alto = Math.max(margenVertical * 2 + lineas.size() * ALTO_LINEA,
					40f * PT_POR_MM);

			try (PDDocument pdf = new PDDocument()) {
				PDPage pagina = new PDPage(new PDRectangle(ancho, alto));
				pdf.addPage(pagina);
				PDType1Font fuente = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
				try (PDPageContentStream cs = new PDPageContentStream(pdf, pagina)) {
					dibujar(cs, fuente, lineas, imprimibles, margenIzquierdo, margenVertical,
							alto, celda, tamano, tamanoDestacado);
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
	private static void dibujar(PDPageContentStream cs, PDType1Font fuente,
			List<TicketRenderer.Linea> lineas, float imprimibles, float margenIzquierdo,
			float margenVertical, float alto, float celda, float tamano,
			float tamanoDestacado) throws IOException {
		float y = alto - margenVertical;
		for (TicketRenderer.Linea linea : lineas) {
			if (linea.destacada()) {
				centrado(cs, fuente, linea.texto(), imprimibles, margenIzquierdo, y,
						tamanoDestacado);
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
			y -= ALTO_LINEA;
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
