package com.lavacontrol.order;

import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.shared.Peso;

import java.util.Objects;

/**
 * Línea de una orden con el <em>snapshot</em> ya resuelto por el servidor
 * (spec §7): servicio, variante y precios salen del catálogo del lado del
 * servidor; el navegador solo aporta cantidad, peso y, en
 * {@code PRECIO_VARIABLE}, el monto capturado. Nunca se acepta un precio
 * validado desde el navegador.
 *
 * <p>{@code variante} es {@code null} solo en {@code PRECIO_VARIABLE}
 * (costura no tiene variantes, spec §5.2); en los demás tipos la calculadora
 * exige variante, porque de ahí sale el precio. {@code montoCentavos} es el
 * monto que captura el operador en costura —guardado como
 * {@code orden_item.precio_unitario_centavos}— y vale 0 en los demás tipos.
 * {@code multiplicador} es una propiedad de la línea (spec §7.1): 1 en Fase 1.
 * {@code pendiente} marca el secado «por pesar en seco» (ADR-056): solo el
 * servicio {@code SECADO} con peso 0 lo admite; con la marca el subtotal es
 * 0 y la línea espera la báscula.</p>
 */
public record LineaOrden(
		Servicio servicio,
		VarianteServicio variante,
		int cantidad,
		Peso peso,
		long montoCentavos,
		int multiplicador,
		boolean pendiente) {

	/** Línea con el multiplicador de Fase 1, sin pendiente. */
	public LineaOrden(Servicio servicio, VarianteServicio variante, int cantidad, Peso peso,
			long montoCentavos, int multiplicador) {
		this(servicio, variante, cantidad, peso, montoCentavos, multiplicador, false);
	}

	/** Línea con el multiplicador de Fase 1 y su marca de pendiente. */
	public LineaOrden(Servicio servicio, VarianteServicio variante, int cantidad, Peso peso,
			long montoCentavos) {
		this(servicio, variante, cantidad, peso, montoCentavos, 1, false);
	}

	public LineaOrden {
		Objects.requireNonNull(servicio, "la línea requiere un servicio");
		Objects.requireNonNull(peso, "la línea requiere un peso");
	}

}
