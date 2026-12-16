package com.lavacontrol.catalogo;

import java.time.LocalDate;

/**
 * Promoción vigente de un servicio (tabla {@code promocion}, V1/V2): precio
 * por kilo promocional en el día de semana indicado (ISO: lunes 1 … domingo
 * 7), con vigencia por fechas. La de miércoles de LAVADO a 1800¢/kg viene
 * sembrada desde V2.
 */
public record Promocion(long id, String nombre, int diaSemana, long servicioId,
		long precioPromocionalKgCentavos, boolean requierePagoAnticipado,
		LocalDate vigenteDesde, LocalDate vigenteHasta, boolean activo) {

	/** ¿La promoción está vigente en la fecha dada? */
	public boolean vigenteEn(LocalDate fecha) {
		return activo && fecha.getDayOfWeek().getValue() == diaSemana
				&& !fecha.isBefore(vigenteDesde)
				&& (vigenteHasta == null || !fecha.isAfter(vigenteHasta));
	}
}
