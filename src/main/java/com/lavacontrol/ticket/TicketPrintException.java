package com.lavacontrol.ticket;

/**
 * Falla al producir o enviar un ticket (spec §11.3): la cola la convierte en
 * trabajo {@code FALLIDO} y ofrece reimpresión; nunca marca {@code IMPRESO}
 * un trabajo que no salió.
 */
public class TicketPrintException extends Exception {

	public TicketPrintException(String mensaje) {
		super(mensaje);
	}

	public TicketPrintException(String mensaje, Throwable causa) {
		super(mensaje, causa);
	}

}
