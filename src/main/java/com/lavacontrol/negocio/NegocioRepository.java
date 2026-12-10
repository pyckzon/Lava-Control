package com.lavacontrol.negocio;

import java.time.Instant;
import java.util.Optional;

/**
 * Persistencia de la identidad del negocio. Hay una sola fila con
 * {@code id = 1}; guardar es un upsert, no un alta ni una actualización
 * separadas (ADR-045).
 */
public interface NegocioRepository {

	/** La fila única, vacía si aún no se completó la configuración inicial. */
	Optional<DatosNegocio> actual();

	/** Inserta o reemplaza la fila única con la marca de tiempo indicada. */
	void guardar(DatosNegocio datos, Instant ahora);

}
