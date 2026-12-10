package com.lavacontrol.audit;

/**
 * Fila de la pantalla de auditoría: el evento con el nombre del actor
 * resuelto desde {@code usuario} (nulo cuando no hay actor).
 */
public record AuditoriaFila(EventoAuditoria evento, String actorNombre) {

}
