package com.lavacontrol.order;

/**
 * Modo de entrega del domicilio (ADR-056): define el factor de viaje de la
 * fórmula de §5.1.3. Solo existen los dos modos de esta fase y el factor
 * viaja dentro del propio enum —no se puede elegir otro número—; el admin
 * sigue sin editar la fórmula desde la interfaz.
 */
public enum ModoDomicilio {

	/** Recoger y entregar: ida y vuelta completa (factor 4). */
	COMPLETO(4),

	/** Solo entrega: solo la ida (factor 2, la mitad). */
	SOLO_ENTREGA(2);

	private final int factorViaje;

	ModoDomicilio(int factorViaje) {
		this.factorViaje = factorViaje;
	}

	/** Factor de viaje de este modo:4 o2 (ADR-056). */
	public int factorViaje() {
		return this.factorViaje;
	}

	/** Etiqueta en español para la pantalla. */
	public String etiqueta() {
		return this == COMPLETO ? "Recoger y entregar" : "Solo entrega";
	}

}
