package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.Peso;

/**
 * Resultado del cálculo de una línea (spec §7.1): su subtotal; el peso con el
 * que se facturó —el máximo entre el capturado y el mínimo del servicio, solo
 * en líneas {@code POR_KG}; cero en las demás—; la comisión que define la
 * variante del servicio (planchado y planchado especial; cero cuando la
 * variante no define ninguna y siempre cero en {@code PRECIO_VARIABLE}, que
 * no comisiona) y el IVA de la línea.
 *
 * <p>El IVA de la línea es <strong>informativo</strong>: sirve solo para el
 * detalle del ticket. El IVA que se reporta es el de la orden y jamás se
 * obtiene sumando estos valores (spec §7.1, ADR-038).</p>
 */
public record LineaCalculada(Dinero subtotal, Peso pesoFacturable, Dinero comision, Dinero iva) {
}
