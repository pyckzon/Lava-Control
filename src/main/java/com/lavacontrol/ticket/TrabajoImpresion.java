package com.lavacontrol.ticket;

import java.time.Instant;
import java.util.Objects;

/**
 * Fila de {@code ticket_impresion} (spec §11.4): cada copia es un trabajo
 * independiente con sus intentos. Los originales tienen
 * {@code reimpresion_de = null} y el índice parcial {@code ux_ticket_original}
 * garantiza una sola original por (orden, copia); una reimpresión siempre
 * apunta al trabajo anterior y nunca duplica la original.
 */
public record TrabajoImpresion(
		long id,
		long ordenId,
		TicketCopy copia,
		EstadoTrabajo estado,
		int intentos,
		Instant claimadoAt,
		Instant impresoAt,
		long usuarioId,
		Long reimpresionDe,
		Instant creadoAt) {

	public TrabajoImpresion {
		Objects.requireNonNull(copia, "la copia no puede ser nula");
		Objects.requireNonNull(estado, "el estado no puede ser nulo");
		Objects.requireNonNull(creadoAt, "creado_at no puede ser nulo");
	}

	/** ¿Es uno de los tres originales de la orden? */
	public boolean esOriginal() {
		return reimpresionDe == null;
	}

}
