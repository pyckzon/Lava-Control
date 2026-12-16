package com.lavacontrol.order;

import java.util.List;

/**
 * Persistencia de {@code pago} (V10): solo inserción y lectura —la tabla
 * es inmutable desde la app, sin UPDATE ni DELETE de pagos—.
 */
public interface PagoRepository {

	/** Inserta un pago y devuelve su id. */
	long insertar(Pago pago);

	/** Pagos de la orden, del más antiguo al más reciente. */
	List<Pago> porOrden(long ordenId);

	/** Suma pagada de la orden (0 si no hay pagos). */
	long sumaPorOrden(long ordenId);
}
