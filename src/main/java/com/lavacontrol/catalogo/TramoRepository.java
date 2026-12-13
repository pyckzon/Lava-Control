package com.lavacontrol.catalogo;

import java.util.List;

/**
 * Acceso a {@code servicio_tramo} (ADR-049). Los tramos nunca se borran: solo
 * se desactivan (ADR-046), como el resto del catálogo.
 */
public interface TramoRepository {

	/** Todos los tramos de un servicio, en orden ascendente por unidades. */
	List<Tramo> listarPorServicio(long servicioId);

	/**
	 * Todos los tramos del catálogo, activos e inactivos: la pantalla de
	 * administración muestra también los que están de baja para poder
	 * reactivarlos, y la regla de venta filtra por {@code activo}.
	 */
	List<Tramo> listarTodos();

	/** Alta de un tramo; devuelve su id. */
	long insertar(long servicioId, int desde, int hasta, long precioTotalCentavos, int orden);

	/**
	 * Guarda la fila completa de un tramo: precio, rango, orden y lo deja
	 * activo. La tabla que guarda {@link TramoService} es la de 1 a 12 con una
	 * unidad por fila, así que esto también normaliza una fila vieja con rango
	 * multi-unidad (ADR-049).
	 */
	void actualizar(long id, int desde, int hasta, long precioTotalCentavos, int orden);

	/** Baja lógica: el tramo sale del cálculo y sigue en el historial. */
	void desactivar(long id);

}
