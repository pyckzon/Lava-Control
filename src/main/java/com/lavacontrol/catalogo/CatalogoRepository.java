package com.lavacontrol.catalogo;

import java.util.List;
import java.util.Optional;

/**
 * Acceso a {@code servicio} y {@code servicio_variante}. Los servicios y las
 * variantes nunca se borran: solo se desactivan (ADR-046).
 */
public interface CatalogoRepository {

	/** Todos los servicios con sus variantes, en el orden del catálogo. */
	List<Servicio> todos();

	Optional<Servicio> porId(long id);

	Optional<VarianteServicio> variantePorId(long id);

	/** Para derivar el código sin chocar con uno existente. */
	boolean existeCodigo(String codigo);

	/** Siguiente posición de la columna {@code orden}. */
	int siguienteOrden();

	long insertarServicio(String codigo, String nombre, TipoCalculo tipo, long minimoGramos,
			long minimoCentavos, boolean requiereAutorizacion, boolean activo, int orden);

	void actualizarServicio(long id, String nombre, long minimoGramos, long minimoCentavos);

	void actualizarActivoServicio(long id, boolean activo);

	long insertarVariante(long servicioId, String nombre, long precioCentavos,
			Long precioComisionCentavos, boolean esGrande, boolean esExtraGrande, boolean activo);

	void actualizarVariante(long id, String nombre, long precioCentavos,
			Long precioComisionCentavos);

	void actualizarActivoVariante(long id, boolean activo);

}
