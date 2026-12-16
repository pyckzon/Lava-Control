package com.lavacontrol.order;

/** Métodos de pago aceptados al registrar un pago (Fase 2). */
public enum MetodoPago {

	EFECTIVO, TARJETA, TRANSFERENCIA;

	/** Nombre para mostrar en pantallas y tickets, en español. */
	public String etiqueta() {
		return switch (this) {
			case EFECTIVO -> "Efectivo";
			case TARJETA -> "Tarjeta";
			case TRANSFERENCIA -> "Transferencia";
		};
	}

	/** ¿El método admite aplicar la promoción de miércoles? */
	public boolean admitePromocion() {
		return this == EFECTIVO || this == TRANSFERENCIA;
	}
}
