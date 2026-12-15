package com.lavacontrol.ticket;

/**
 * Las tres copias de una orden (spec §11.1), en el orden en que se encolan:
 * {@code CLIENTE} con precios, {@code CONTROL} con los datos internos y
 * {@code CANASTA} con el folio grande y los servicios sin precios.
 */
public enum TicketCopy {

	CLIENTE, CONTROL, CANASTA;

	/** Nombre para mostrar en pantallas, en español (Fase 1.1). */
	public String etiqueta() {
		return switch (this) {
			case CLIENTE -> "Cliente";
			case CONTROL -> "Control";
			case CANASTA -> "Canasta";
		};
	}

}
