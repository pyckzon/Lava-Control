package com.lavacontrol.ticket;

/**
 * Puerto de impresión (spec §11.3): recibe el documento ya construido y la
 * copia a producir. Los adaptadores son {@code PdfTicketPrinter},
 * {@code EscPosTicketPrinter} y {@code FakeTicketPrinter}; la selección es
 * por configuración ({@code lava.print.mode}).
 */
public interface TicketPrinter {

	void print(TicketDoc doc, TicketCopy copy) throws TicketPrintException;

}
