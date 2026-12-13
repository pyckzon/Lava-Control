package com.lavacontrol.ticket;

/**
 * Las tres copias de una orden (spec §11.1), en el orden en que se encolan:
 * {@code CLIENTE} con precios, {@code CONTROL} con los datos internos y
 * {@code CANASTA} con el folio grande y los servicios sin precios.
 */
public enum TicketCopy {

	CLIENTE, CONTROL, CANASTA

}
