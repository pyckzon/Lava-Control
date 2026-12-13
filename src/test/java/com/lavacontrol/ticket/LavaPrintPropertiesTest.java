package com.lavacontrol.ticket;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Configuración de impresión (spec §11.3): defaults, normalización del modo,
 * rechazo claro de columnas no positivas y el switch de `TicketConfig` que
 * elige el adaptador (revisión LOW-8).
 */
class LavaPrintPropertiesTest {

	@Test
	void losDefaultsSonPdfTicketsY80Milimetros() {
		LavaPrintProperties propiedades = new LavaPrintProperties(null, null, 0, 48, null);

		assertThat(propiedades.mode()).isEqualTo("pdf");
		assertThat(propiedades.outputDir()).isEqualTo("./tickets");
		assertThat(propiedades.paperWidthMm()).isEqualTo(80);
		assertThat(propiedades.columns()).isEqualTo(48);
		assertThat(propiedades.printerName()).isEmpty();
	}

	@Test
	void elModoSeNormalizaYSoloAdmiteLosTresValores() {
		assertThat(new LavaPrintProperties("PDF", "./tickets", 80, 48, "").mode())
			.isEqualTo("pdf");
		assertThat(new LavaPrintProperties(" EscPos ", "./tickets", 80, 48, "").mode())
			.isEqualTo("escpos");

		assertThatThrownBy(() -> new LavaPrintProperties("inkjet", "./tickets", 80, 48, ""))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("pdf, escpos o fake");
	}

	@Test
	void columnasNoPositivasSeRechazanConMensajeClaro() {
		assertThatThrownBy(() -> new LavaPrintProperties("pdf", "./tickets", 80, 0, ""))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("lava.print.columns")
			.hasMessageContaining("48");

		assertThatThrownBy(() -> new LavaPrintProperties("pdf", "./tickets", 80, -5, ""))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("lava.print.columns");
	}

	@Test
	void elSwitchDeModosEligeElAdaptadorYElRenderizadorGobiernaLasColumnas() {
		TicketConfig config = new TicketConfig();

		TicketRenderer renderer = config
			.ticketRenderer(new LavaPrintProperties("pdf", "./tickets", 80, 48, ""));
		assertThat(renderer.columnas()).isEqualTo(48);

		assertThat(config.ticketPrinter(
				new LavaPrintProperties("pdf", "./tickets", 80, 48, ""), renderer))
			.isInstanceOf(PdfTicketPrinter.class);
		assertThat(config.ticketPrinter(
				new LavaPrintProperties("fake", "./tickets", 80, 48, ""), renderer))
			.isInstanceOf(FakeTicketPrinter.class);
		assertThat(config.ticketPrinter(
				new LavaPrintProperties("escpos", "./tickets", 80, 48, "Impresora"), renderer))
			.isInstanceOf(EscPosTicketPrinter.class);
	}

}
