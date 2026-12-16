package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

import java.util.Objects;

/**
 * Pago que pide la captura o el registro posterior (Fase 2): monto en
 * centavos, método, referencia opcional (tarjeta/transferencia) y, solo en
 * efectivo, el monto recibido del cliente —del que sale el cambio—. Un
 * {@code PagoSolicitado} con monto 0 (o {@code null} en el llamador) es
 * «sin pago» y el servicio lo normaliza a {@code null} al persistir.
 */
public record PagoSolicitado(Dinero monto, MetodoPago metodo, String referencia,
		Dinero recibido) {

	public PagoSolicitado {
		Objects.requireNonNull(monto, "el monto pagado no puede ser nulo");
	}

	/** ¿Este pago trae monto (> 0)? */
	public boolean tieneMonto() {
		return monto.centavos() > 0;
	}
}
