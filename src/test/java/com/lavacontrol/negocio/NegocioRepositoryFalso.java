package com.lavacontrol.negocio;

import java.time.Instant;
import java.util.Optional;

/**
 * Doble sin base de datos de {@link NegocioRepository} para las pruebas de
 * unidad: guarda la única fila sin base de datos y cuenta cuántas veces se escribió.
 */
public class NegocioRepositoryFalso implements NegocioRepository {

	private DatosNegocio fila;
	private Instant ultimaActualizacion;
	private int vecesGuardado;

	@Override
	public Optional<DatosNegocio> actual() {
		return Optional.ofNullable(fila);
	}

	@Override
	public void guardar(DatosNegocio datos, Instant ahora) {
		vecesGuardado++;
		this.fila = datos;
		this.ultimaActualizacion = ahora;
	}

	/** Veces que se escribió la fila, para detectar escrituras de más. */
	public int vecesGuardado() {
		return this.vecesGuardado;
	}

	/** Instante de la última escritura, para verificar el reloj inyectado. */
	public Optional<Instant> ultimaActualizacion() {
		return Optional.ofNullable(this.ultimaActualizacion);
	}

}
