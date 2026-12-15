package com.lavacontrol.ticket;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Etiquetas llanas de copias y estados de ticket en pantalla (Fase 1.1). */
class TicketEtiquetasTest {

	@Test
	void lasCopiasSeDicenClienteControlYCanasta() {
		assertThat(TicketCopy.CLIENTE.etiqueta()).isEqualTo("Cliente");
		assertThat(TicketCopy.CONTROL.etiqueta()).isEqualTo("Control");
		assertThat(TicketCopy.CANASTA.etiqueta()).isEqualTo("Canasta");
	}

	@Test
	void losEstadosSeDicenEnLlano() {
		assertThat(EstadoTrabajo.PENDIENTE.etiqueta()).isEqualTo("Pendiente");
		assertThat(EstadoTrabajo.EN_PROCESO.etiqueta()).isEqualTo("En proceso");
		assertThat(EstadoTrabajo.IMPRESO.etiqueta()).isEqualTo("Impreso");
		assertThat(EstadoTrabajo.FALLIDO.etiqueta()).isEqualTo("Fallido");
	}
}
