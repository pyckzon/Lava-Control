package com.lavacontrol.order;

/**
 * Fila de la pantalla de búsqueda de órdenes (spec §14): la orden sin sus
 * ítems, el nombre y teléfono del cliente tal como vienen de las columnas —
 * sin construir un {@code Cliente} completo con datos inventados— y el aviso
 * de costura pendiente de autorización (spec §10) cuando aplica. El
 * repositorio la arma en una sola consulta para no hacer una lectura por
 * fila.
 */
public record OrdenEnLista(Orden orden, String clienteNombre, String clienteTelefono,
		boolean costuraPendiente, int almacenamientoDias, long almacenamientoCentavos) {

	/** La misma fila con el cargo de almacenamiento calculado (ADR-062). */
	public OrdenEnLista conAlmacenamiento(int dias, long centavos) {
		return new OrdenEnLista(orden, clienteNombre, clienteTelefono, costuraPendiente,
				dias, centavos);
	}
}
