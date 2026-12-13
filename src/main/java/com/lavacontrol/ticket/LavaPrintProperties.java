package com.lavacontrol.ticket;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

/**
 * Configuración de impresión (spec §11.3 y §15). El ancho y las columnas
 * viven aquí, nunca en el código (ADR-050): con 48 —Font A a 80 mm— la
 * descripción admite 29 caracteres; con 64 se recalcula todo.
 *
 * @param mode         adaptador a usar: {@code pdf | escpos | fake}
 * @param outputDir    carpeta de los PDF ({@code LAVA_TICKET_OUTPUT_DIR})
 * @param paperWidthMm ancho del papel en milímetros ({@code LAVA_PAPER_WIDTH_MM})
 * @param columns      columnas por línea ({@code LAVA_TICKET_COLUMNS})
 * @param printerName  impresora ESC/POS por nombre de {@code javax.print}
 *                     ({@code LAVA_PRINTER_NAME}); solo en {@code escpos}
 */
@ConfigurationProperties(prefix = "lava.print")
public record LavaPrintProperties(
		String mode,
		String outputDir,
		int paperWidthMm,
		int columns,
		String printerName) {

	public static final String MODO_PDF = "pdf";
	public static final String MODO_ESCPOS = "escpos";
	public static final String MODO_FAKE = "fake";

	public LavaPrintProperties {
		mode = (mode == null || mode.isBlank()) ? MODO_PDF
				: mode.trim().toLowerCase(Locale.ROOT);
		if (!MODO_PDF.equals(mode) && !MODO_ESCPOS.equals(mode) && !MODO_FAKE.equals(mode)) {
			throw new IllegalArgumentException(
					"lava.print.mode debe ser pdf, escpos o fake: \"" + mode + "\".");
		}
		outputDir = (outputDir == null || outputDir.isBlank()) ? "./tickets" : outputDir.trim();
		if (paperWidthMm <= 0) {
			paperWidthMm = 80;
		}
		if (columns <= 0) {
			// Columnas sin sentido: se rechaza con mensaje claro en lugar de
			// caer en un render vacío (revisión M-3).
			throw new IllegalArgumentException(
					"lava.print.columns debe ser un número positivo, por ejemplo 48: "
							+ columns + ".");
		}
		printerName = printerName == null ? "" : printerName.trim();
	}

}
