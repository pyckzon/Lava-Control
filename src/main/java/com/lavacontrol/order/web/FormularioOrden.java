package com.lavacontrol.order.web;

import java.util.ArrayList;
import java.util.List;

/**
 * Formulario de la captura de orden (UX §4): una sola página con el cliente,
 * las líneas ya agregadas como campos ocultos y la línea que se está
 * agregando. Los totales nunca viajan en el formulario: los calcula el
 * servidor con {@code CalculadoraOrden} en cada vista previa y al guardar.
 *
 * <p>Las líneas usan índices ({@code lineas[0].servicioId}…); los campos
 * planos describen a la línea que se está agregando o la que se agregará con
 * el guardado.</p>
 */
public class FormularioOrden {

	private Long clienteId;
	private List<FormularioLinea> lineas = new ArrayList<>();

	private Long servicioId;
	private Long varianteId;
	private String peso;
	private String cantidad;
	private String monto;
	private String descripcion;
	private String cargas;

	public FormularioOrden() {
	}

	public Long getClienteId() {
		return this.clienteId;
	}

	public void setClienteId(Long clienteId) {
		this.clienteId = clienteId;
	}

	public List<FormularioLinea> getLineas() {
		return this.lineas;
	}

	public void setLineas(List<FormularioLinea> lineas) {
		this.lineas = lineas;
	}

	public Long getServicioId() {
		return this.servicioId;
	}

	public void setServicioId(Long servicioId) {
		this.servicioId = servicioId;
	}

	public Long getVarianteId() {
		return this.varianteId;
	}

	public void setVarianteId(Long varianteId) {
		this.varianteId = varianteId;
	}

	public String getPeso() {
		return this.peso;
	}

	public void setPeso(String peso) {
		this.peso = peso;
	}

	public String getCantidad() {
		return this.cantidad;
	}

	public void setCantidad(String cantidad) {
		this.cantidad = cantidad;
	}

	public String getMonto() {
		return this.monto;
	}

	public void setMonto(String monto) {
		this.monto = monto;
	}

	public String getDescripcion() {
		return this.descripcion;
	}

	public void setDescripcion(String descripcion) {
		this.descripcion = descripcion;
	}

	public String getCargas() {
		return this.cargas;
	}

	public void setCargas(String cargas) {
		this.cargas = cargas;
	}

}
