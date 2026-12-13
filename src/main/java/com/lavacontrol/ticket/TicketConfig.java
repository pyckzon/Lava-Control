package com.lavacontrol.ticket;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Publica la configuración, el renderizador y el adaptador elegido por
 * {@code lava.print.mode} (spec §11.3): {@code pdf | escpos | fake}. El
 * default de producción sigue siendo {@code pdf} hasta validar la impresora
 * física (ADR-050).
 */
@Configuration
@EnableConfigurationProperties(LavaPrintProperties.class)
public class TicketConfig {

	/** El renderizador gobierna el ancho con {@code lava.print.columns}. */
	@Bean
	TicketRenderer ticketRenderer(LavaPrintProperties propiedades) {
		return new TicketRenderer(propiedades.columns());
	}

	/** Adaptador único de la cola, según el modo configurado. */
	@Bean
	TicketPrinter ticketPrinter(LavaPrintProperties propiedades, TicketRenderer renderizador) {
		return switch (propiedades.mode()) {
			case LavaPrintProperties.MODO_ESCPOS -> new EscPosTicketPrinter(propiedades,
					renderizador);
			case LavaPrintProperties.MODO_FAKE -> new FakeTicketPrinter(renderizador);
			case LavaPrintProperties.MODO_PDF -> new PdfTicketPrinter(propiedades, renderizador);
			default -> throw new IllegalStateException(
					"Modo de impresión no reconocido: " + propiedades.mode());
		};
	}

}
