package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.Peso;

import java.util.Objects;

/**
 * Línea persistida de {@code orden_item} (spec §4): el snapshot de lo que se
 * cobró en el momento de crear la orden, para que un cambio posterior de
 * precios no altere el histórico.
 *
 * <p>{@code varianteId} es nulo en {@code PRECIO_VARIABLE}; {@code autorizadoPor}
 * queda nulo solo en las líneas cuyo servicio requiere autorización (§10).
 * {@code precioUnitario} es informativo según el tipo de cálculo: el precio de
 * la variante (por kilo en {@code POR_KG}), el monto capturado en costura y 0
 * en las líneas con tramos, donde manda el subtotal prorrateado.</p>
 */
public record OrdenItem(
		long id,
		long ordenId,
		int linea,
		long servicioId,
		Long varianteId,
		String descripcion,
		int cantidad,
		Peso peso,
		Peso pesoFacturable,
		int cargas,
		Dinero precioUnitario,
		int multiplicador,
		Dinero subtotal,
		Dinero iva,
		boolean promocionAplicada,
		Dinero ahorroPromocion,
		EstadoServicio estado,
		Long autorizadoPor,
		String observaciones) {

	public OrdenItem {
		Objects.requireNonNull(descripcion, "la descripción no puede ser nula");
		Objects.requireNonNull(peso, "el peso no puede ser nulo");
		Objects.requireNonNull(pesoFacturable, "el peso facturable no puede ser nulo");
		Objects.requireNonNull(precioUnitario, "el precio unitario no puede ser nulo");
		Objects.requireNonNull(subtotal, "el subtotal no puede ser nulo");
		Objects.requireNonNull(iva, "el IVA no puede ser nulo");
		Objects.requireNonNull(ahorroPromocion, "el ahorro de promoción no puede ser nulo");
		Objects.requireNonNull(estado, "el estado del servicio no puede ser nulo");
	}

}
