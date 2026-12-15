package com.lavacontrol.ticket;

import java.util.List;
import java.util.Optional;

/**
 * Persistencia de {@code ticket_impresion} (spec §11.4), SQL explícito con
 * {@code JdbcClient}. El índice parcial {@code ux_ticket_original} es la
 * garantía de idempotencia: una sola copia original por (orden, copia).
 */
public interface TrabajoImpresionRepository {

	/**
	 * Inserta las tres copias originales como {@code PENDIENTE} sin duplicar
	 * las que ya existen (el {@code NOT EXISTS} evita chocar con el índice
	 * parcial; el índice sigue siendo la red de seguridad).
	 */
	void insertarOriginales(long ordenId, long usuarioId, long creadoAt);

	/**
	 * Inserta una reimpresión {@code PENDIENTE} referenciada al último trabajo
	 * de esa copia y devuelve su id. Los originales no se tocan.
	 */
	long insertarReimpresion(long ordenId, TicketCopy copia, long reimpresionDe, long usuarioId,
			long creadoAt);

	/** Trabajos {@code PENDIENTE}, de menor a mayor id, sin tope: cada uno
	 *  se intenta una vez por pasada y termina en {@code IMPRESO} o
	 *  {@code FALLIDO}, así que una sola pasada drena la cola (§11.4). */
	List<TrabajoImpresion> pendientes();

	/**
	 * Reclama el trabajo en dos pasos (spec §11.4):
	 * {@code PENDIENTE → EN_PROCESO} con {@code claimado_at} e
	 * {@code intentos + 1}. Devuelve las filas: 0 significa que otro proceso
	 * ya lo tomó.
	 */
	int reclamar(long id, long claimadoAt);

	/** {@code EN_PROCESO → IMPRESO} con su marca de impresión. */
	int marcarImpreso(long id, long impresoAt);

	/** {@code EN_PROCESO → FALLIDO}: no salió y queda reimprimible. */
	int marcarFallido(long id);

	/**
	 * Todos los trabajos {@code EN_PROCESO}: la cola decide cuáles son
	 * huérfanos contra el corte de 2 minutos (spec §11.4, ADR-040). Se
	 * consultan primero para no leer el reloj cuando no hay nada que
	 * recuperar (el arranque con la base vacía no lo toca).
	 */
	List<TrabajoImpresion> enProceso();

	Optional<TrabajoImpresion> porId(long id);

	/** Todos los trabajos de la orden (originales y reimpresiones), por id. */
	List<TrabajoImpresion> todosDe(long ordenId);

	/** El trabajo más reciente de la copia; vacío si la orden no la tiene. */
	Optional<TrabajoImpresion> ultimoDe(long ordenId, TicketCopy copia);

	/** Cuántas reimpresiones de esa copia hay hasta ese trabajo (para el N.º X). */
	long reimpresionesHasta(long trabajoId);

	/** Total de órdenes con problema de ticket y el folio de la primera. */
	record Problemas(int total, String primerFolio) {
	}

	/**
	 * Problemas de ticket para el Panel (Tanda B) en una sola consulta de
	 * conteo + primer folio, sin materializar la lista: el último trabajo
	 * de alguna copia quedó FALLIDO, o la orden cambió después de su
	 * última impresión. El «primero» es el de la orden más reciente.
	 */
	Problemas problemasDeTicket();

}
