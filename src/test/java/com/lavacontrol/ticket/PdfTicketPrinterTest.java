package com.lavacontrol.ticket;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Adaptador PDF (spec §11.3 y §16.4): tres archivos con folio y copia en el
 * nombre, página de 80 mm de ancho, texto extraíble con acentos y total, y
 * fallo explícito cuando la carpeta no se puede escribir. Sin impresora.
 */
class PdfTicketPrinterTest {

	@TempDir
	Path carpeta;

	private TicketRenderer renderizador;
	private PdfTicketPrinter impresora;

	@BeforeEach
	void preparar() {
		renderizador = new TicketRenderer(48);
		impresora = new PdfTicketPrinter(
				new LavaPrintProperties("pdf", carpeta.toString(), 80, 48, ""), renderizador);
	}

	@Test
	void generaUnPdfPorCopiaConElFolioYLaCopiaEnElNombre() throws Exception {
		TicketDoc documento = documentoEjemplo();

		for (TicketCopy copia : TicketCopy.values()) {
			impresora.print(documento, copia);
		}

		assertThat(carpeta.resolve("LAV-2026-000001-CLIENTE.pdf")).exists();
		assertThat(carpeta.resolve("LAV-2026-000001-CONTROL.pdf")).exists();
		assertThat(carpeta.resolve("LAV-2026-000001-CANASTA.pdf")).exists();
		try (var archivos = Files.list(carpeta)) {
			assertThat(archivos.count()).isEqualTo(3);
		}
	}

	@Test
	void laPaginaMide80MilimetrosDeAnchoYAltoSegunElContenido() throws Exception {
		impresora.print(documentoEjemplo(), TicketCopy.CLIENTE);

		try (PDDocument pdf = Loader.loadPDF(archivo("CLIENTE").toFile())) {
			assertThat(pdf.getNumberOfPages()).isEqualTo(1);
			float ancho = pdf.getPage(0).getMediaBox().getWidth();
			float esperado = 80 * 72f / 25.4f;
			assertThat(ancho).isCloseTo(esperado, within(0.01f));
			// Alto variable: según el número de líneas, con su margen.
			float alto = pdf.getPage(0).getMediaBox().getHeight();
			assertThat(alto).isGreaterThan(15 * 11f);
		}
	}

	@Test
	void elTextoSeExtraeConAcentosFolioYTotal() throws Exception {
		impresora.print(documentoEjemplo(), TicketCopy.CLIENTE);

		String texto = extraer(archivo("CLIENTE"));

		assertThat(texto).contains("LAV-2026-000001").contains("María Fernández")
			.contains("Sintética").contains("$124.00").contains("IVA incluido 16%: $19.84");
	}

	@Test
	void laCanastaSeExtraeSinNingunImporte() throws Exception {
		impresora.print(documentoEjemplo(), TicketCopy.CANASTA);

		String texto = extraer(archivo("CANASTA"));

		// Solo nombre, servicios sin precios y folio (ADR-055): ni total, ni
		// IVA, ni el costo del domicilio —que ahí es solo texto—.
		assertThat(texto).doesNotContain("$").contains("LAV-2026-000001")
			.contains("Cliente: María Fernández")
			.contains("Lavado 6.2 kg")
			.contains("Servicio a domicilio")
			.doesNotContain("Total");
	}

	@Test
	void elFolioEsExtraibleYConFuenteMayorEnLasTresCopias() throws Exception {
		float celda = 72f * 72f / 25.4f / 48;
		for (TicketCopy copia : TicketCopy.values()) {
			impresora.print(documentoEjemplo(), copia);
			java.util.Map<String, Float> tamanos = tamanosPorTexto(archivo(copia.name()));

			// El fragmento extraído es la línea «Folio: …» completa.
			String claveFolio = tamanos.keySet().stream()
				.filter(clave -> clave.contains("LAV-2026-000001"))
				.findFirst().orElse(null);
			assertThat(claveFolio).as("%s: folio extraíble con etiqueta", copia)
				.isNotNull();
			// Destacado legible en 80 mm: ≥14pt, mayor que el cuerpo y el
			// texto completo («Folio: …») cabe en el área imprimible.
			assertThat(claveFolio).as("%s: folio con etiqueta", copia)
				.startsWith("Folio:");
			assertThat(tamanos.get(claveFolio))
				.as("%s: folio grande y legible", copia)
				.isGreaterThanOrEqualTo(14f)
				.isGreaterThan(celda + 0.05f);
			PDType1Font fuente = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
			float anchoFolio = fuente.getStringWidth(claveFolio) / 1000f
					* tamanos.get(claveFolio);
			assertThat(anchoFolio).as("%s: el folio cabe sin recorte", copia)
				.isLessThanOrEqualTo(72f * 72f / 25.4f + 0.01f);
		}
	}

	/** Luminancia de la imagen renderizada (sin el artefacto javase de ZXing). */
	private static com.google.zxing.LuminanceSource luminancia(
			java.awt.image.BufferedImage imagen) {
		int ancho = imagen.getWidth();
		int alto = imagen.getHeight();
		byte[] matriz = new byte[ancho * alto];
		for (int y = 0; y < alto; y++) {
			for (int x = 0; x < ancho; x++) {
				int rgb = imagen.getRGB(x, y);
				int r = (rgb >> 16) & 0xFF;
				int g = (rgb >> 8) & 0xFF;
				int b = rgb & 0xFF;
				matriz[y * ancho + x] = (byte) ((r * 299 + g * 587 + b * 114) / 1000);
			}
		}
		return new com.google.zxing.LuminanceSource(ancho, alto) {
			@Override
			public byte[] getRow(int y, byte[] row) {
				byte[] fila = row == null || row.length < ancho ? new byte[ancho] : row;
				System.arraycopy(matriz, y * ancho, fila, 0, ancho);
				return fila;
			}

			@Override
			public byte[] getMatrix() {
				return matriz;
			}
		};
	}

	/** Tamaño de fuente máximo por fragmento de texto extraído. */
	private static java.util.Map<String, Float> tamanosPorTexto(Path archivo)
			throws Exception {
		java.util.Map<String, Float> tamanos = new java.util.HashMap<>();
		try (PDDocument pdf = Loader.loadPDF(archivo.toFile())) {
			new PDFTextStripper() {
				@Override
				protected void writeString(String text,
						java.util.List<org.apache.pdfbox.text.TextPosition> posiciones)
						throws java.io.IOException {
					if (!posiciones.isEmpty()) {
						tamanos.merge(text.trim(), posiciones.get(0).getFontSize(),
								Math::max);
					}
					super.writeString(text, posiciones);
				}
			}.getText(pdf);
		}
		return tamanos;
	}

	@Test
	void elBarcodeSeDecodificaAlFolioDesdeLaImagenRenderizada() throws Exception {
		for (TicketCopy copia : TicketCopy.values()) {
			impresora.print(documentoEjemplo(), copia);
			try (PDDocument pdf = Loader.loadPDF(archivo(copia.name()).toFile())) {
				java.awt.image.BufferedImage imagen =
						new org.apache.pdfbox.rendering.PDFRenderer(pdf)
							.renderImageWithDPI(0, 200f);
				var bitmap = new com.google.zxing.BinaryBitmap(
						new com.google.zxing.common.HybridBinarizer(luminancia(imagen)));
				String decodificado = new com.google.zxing.oned.Code128Reader()
					.decode(bitmap).getText();
				assertThat(decodificado).as("%s: barcode decodifica el folio", copia)
					.isEqualTo("LAV-2026-000001");
			}
		}
	}

	@Test
	void elCuerpoVaEnCourierMonoespaciadoALAnchoCompletoYElTicketEsMasCorto()
			throws Exception {
		impresora.print(documentoEjemplo(), TicketCopy.CLIENTE);
		Path archivo = archivo("CLIENTE");
		java.util.Map<String, String> fuentes = fuentesPorTexto(archivo);
		java.util.Map<String, Float> tamanos = tamanosPorTexto(archivo);

		// Cuerpo en Courier (no Bold); el folio en Courier-Bold.
		assertThat(fuentes.get("Lavado 6.2 kg")).contains("Courier").doesNotContain("Bold");
		String claveFolio = fuentes.keySet().stream()
			.filter(clave -> clave.contains("LAV-2026-000001")).findFirst().orElse("");
		assertThat(fuentes.get(claveFolio)).contains("Courier-Bold");

		// 48 caracteres a ese tamaño llenan ≥90% del área imprimible.
		PDType1Font courier = new PDType1Font(Standard14Fonts.FontName.COURIER);
		float tamanoCuerpo = tamanos.get("Lavado 6.2 kg");
		float ancho48 = courier.getStringWidth("X".repeat(48)) / 1000f * tamanoCuerpo;
		float imprimibles = 72f * 72f / 25.4f;
		assertThat(ancho48).isGreaterThanOrEqualTo(0.9f * imprimibles);

		// La página queda más corta que con el interlineado fijo de 11pt.
		int lineas = new TicketRenderer(48).lineas(documentoEjemplo(), TicketCopy.CLIENTE)
			.size();
		float altoAnterior = 2 * (8f * 72f / 25.4f) + lineas * 11f + 48f;
		try (PDDocument pdf = Loader.loadPDF(archivo.toFile())) {
			assertThat(pdf.getPage(0).getMediaBox().getHeight())
				.isLessThan(altoAnterior);
		}
	}

	/** Nombre de fuente por fragmento de texto extraído. */
	private static java.util.Map<String, String> fuentesPorTexto(Path archivo)
			throws Exception {
		java.util.Map<String, String> fuentes = new java.util.HashMap<>();
		try (PDDocument pdf = Loader.loadPDF(archivo.toFile())) {
			new PDFTextStripper() {
				@Override
				protected void writeString(String text,
						java.util.List<org.apache.pdfbox.text.TextPosition> posiciones)
						throws java.io.IOException {
					if (!posiciones.isEmpty()) {
						fuentes.putIfAbsent(text.trim(),
								posiciones.get(0).getFont().getName());
					}
					super.writeString(text, posiciones);
				}
			}.getText(pdf);
		}
		return fuentes;
	}

	@Test
	void siLaCarpetaNoSePuedeEscribirFallaConTicketPrintException() throws Exception {
		// El output-dir apunta dentro de un archivo: createDirectories falla.
		Path bloqueado = carpeta.resolve("bloqueado.txt");
		Files.writeString(bloqueado, "no soy una carpeta");
		PdfTicketPrinter rota = new PdfTicketPrinter(
				new LavaPrintProperties("pdf", bloqueado.resolve("sub").toString(), 80, 48, ""),
				renderizador);

		assertThatThrownBy(() -> rota.print(documentoEjemplo(), TicketCopy.CLIENTE))
			.isInstanceOf(TicketPrintException.class)
			.hasMessageContaining("PDF");
	}

	// ------------------------------------------- retícula y nombres (M-3, LOW-7)

	@Test
	void laLineaCabeEnElAreaImprimibleTantoA48ComoA64Columnas() throws Exception {
		// M-3: el tamaño de fuente deriva de la celda (imprimibles/columns),
		// así que cualquier línea de `columns` caracteres cabe en72 mm.
		PDType1Font fuente = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
		float imprimibles = 72 * 72f / 25.4f;

		for (int columnas : new int[] { 48, 64 }) {
			LavaPrintProperties propiedades = new LavaPrintProperties("pdf",
					carpeta.resolve("c" + columnas).toString(), 80, columnas, "");
			TicketRenderer renderer = new TicketRenderer(columnas);
			PdfTicketPrinter impresoraAncha = new PdfTicketPrinter(propiedades, renderer);
			impresoraAncha.print(documentoEjemplo(), TicketCopy.CLIENTE);
			impresoraAncha.print(documentoEjemplo(), TicketCopy.CONTROL);
			impresoraAncha.print(documentoEjemplo(), TicketCopy.CANASTA);

			float celda = imprimibles / columnas;
			for (TicketCopy copia : TicketCopy.values()) {
				for (TicketRenderer.Linea linea : renderer.lineas(documentoEjemplo(), copia)) {
					float tamano = linea.destacada() ? 2 * celda : celda;
					float ancho = fuente.getStringWidth(linea.texto()) / 1000f * tamano;
					assertThat(ancho)
						.as("%s a %d columnas: «%s»", copia, columnas, linea.texto())
						.isLessThanOrEqualTo(imprimibles + 0.01f);
				}
			}
		}
	}

	@Test
	void laReimpresionSeGuardaConSufijoRParaNoSobrescribirAlOriginal() throws Exception {
		TicketDoc documento = documentoEjemplo();

		impresora.print(documento, TicketCopy.CLIENTE);
		impresora.print(documento.conReimpresion("REIMPRESIÓN N.º 2", 2),
				TicketCopy.CLIENTE);

		assertThat(carpeta.resolve("LAV-2026-000001-CLIENTE.pdf")).exists();
		assertThat(carpeta.resolve("LAV-2026-000001-CLIENTE-R2.pdf")).exists();
	}

	@Test
	void rechazaUnFolioConSeparadoresDeRuta() {
		PdfTicketPrinter seguridad = new PdfTicketPrinter(
				new LavaPrintProperties("pdf", carpeta.toString(), 80, 48, ""), renderizador);

		assertThatThrownBy(() -> seguridad.print(documentoConFolio("LAV/2026"),
				TicketCopy.CLIENTE))
			.isInstanceOf(TicketPrintException.class)
			.hasMessageContaining("Folio inválido");
		assertThatThrownBy(() -> seguridad.print(documentoConFolio("LAV..2026"),
				TicketCopy.CLIENTE))
			.isInstanceOf(TicketPrintException.class)
			.hasMessageContaining("Folio inválido");
		assertThatThrownBy(() -> seguridad.print(documentoConFolio("LAV\\2026"),
				TicketCopy.CLIENTE))
			.isInstanceOf(TicketPrintException.class)
			.hasMessageContaining("Folio inválido");
	}

	// --------------------------------------------------------------- apoyo

	private Path archivo(String copia) {
		return carpeta.resolve("LAV-2026-000001-" + copia + ".pdf");
	}

	private static String extraer(Path archivo) throws Exception {
		try (PDDocument pdf = Loader.loadPDF(archivo.toFile())) {
			return new PDFTextStripper().getText(pdf);
		}
	}

	private static TicketDoc documentoEjemplo() {
		return documentoConFolio("LAV-2026-000001");
	}

	private static TicketDoc documentoConFolio(String folio) {
		return new TicketDoc(folio, "13/12/2026", "10:30", "15/12/2026",
				new TicketDoc.Negocio("Lava Limpia Sintética", "Calle Ejemplo #000",
						"0000000000", "Nosotros lo hacemos por ti"),
				"María Fernández", "5551234567", "Calle Sintética #10", "Ana López", "Recibida",
				List.of(new TicketDoc.Linea("Lavado 6.2 kg", "6.2 kg", "$124.00")),
				"$124.00", "$19.84", 8100L, "Recoger antes del viernes",
				new TicketDoc.Planchado(3, 1, 0), null, 0);
	}

}
