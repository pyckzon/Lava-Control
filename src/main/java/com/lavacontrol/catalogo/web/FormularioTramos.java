package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.TramoService;

import java.util.ArrayList;
import java.util.List;

/**
 * Formulario de la tabla de tramos de un servicio (ADR-049). Es una clase con
 * setters (no un {@code record}) para que Spring repinte lo capturado cuando
 * hay errores de validación: los precios llegan <strong>en pesos</strong> tal
 * como los escribió el administrador y los convierte a centavos
 * {@link CapturaPesos} antes de que los valide y los guarde
 * {@link TramoService}.
 */
public class FormularioTramos {

	private Long servicioId;
	/** Precios en pesos, en orden de la tabla (índice 0 = tramo de 1 unidad). */
	private List<String> precios = new ArrayList<>();

	/**
	 * Lo que el administrador envió, conservando el servicio y con las 12
	 * posiciones completas para repintar aunque falte alguna.
	 */
	public static FormularioTramos capturado(long servicioId, List<String> precios) {
		FormularioTramos form = new FormularioTramos();
		form.setServicioId(servicioId);
		if (precios != null) {
			form.setPrecios(new ArrayList<>(precios));
		}
		while (form.precios.size() < TramoService.TOTAL_TRAMOS) {
			form.precios.add("");
		}
		return form;
	}

	public Long getServicioId() {
		return this.servicioId;
	}

	public void setServicioId(Long servicioId) {
		this.servicioId = servicioId;
	}

	public List<String> getPrecios() {
		return this.precios;
	}

	public void setPrecios(List<String> precios) {
		this.precios = precios == null ? new ArrayList<>() : precios;
	}

}
