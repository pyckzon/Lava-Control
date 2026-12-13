package com.lavacontrol.ticket;

import java.util.Optional;

/**
 * Lo que la cola necesita de {@code order} para imprimir (spec §2 y §11.3):
 * el documento ya construido por folio y el folio de una orden por su id.
 * {@code ticket} solo declara estas interfaces —la implementación vive en
 * {@code order}— para no invertir la dependencia: el módulo de tickets
 * nunca consulta la base para armar el documento ni lee la tabla
 * {@code orden} (ADR-053).
 */
public interface TicketDocuments {

	/** El ticket de la orden con ese folio, con todos los datos resueltos. */
	TicketDoc documentoPorFolio(String folio);

	/**
	 * El folio de la orden dueña de un trabajo, para poder pedir su
	 * documento; vacío si la orden ya no existe.
	 */
	Optional<String> folioDe(long ordenId);

}
