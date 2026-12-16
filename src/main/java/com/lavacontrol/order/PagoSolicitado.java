package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

/**
 * Intención de pago capturada (Fase 2, rediseño ADR-061): método y, solo en
 * efectivo, el monto recibido del cliente. El aplicado lo calcula el
 * servidor: en efectivo {@code min(recibido, total-restante)} (el resto es
 * anticipo), en tarjeta/transferencia de captura el total restante; el
 * navegador nunca manda el aplicado ni el cambio finales. En el registro
 * posterior, {@code recibido} de tarjeta/transferencia lleva el monto a
 * aplicar (≤ saldo).
 */
public record PagoSolicitado(MetodoPago metodo, Dinero recibido) {
}
