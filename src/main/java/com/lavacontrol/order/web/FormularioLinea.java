package com.lavacontrol.order.web;

/**
 * Fila ya agregada a la nota, como campo oculto del formulario de captura.
 * Los valores viajan en unidades de dominio (gramos y centavos) para que el
 * guardado final no dependa de cómo se capturó el campo.
 *
 * <p>Los campos son envoltorios y no primitivos: un POST artesanal sin un
 * campo deja {@code null} y la regla de dominio lo rechaza, en vez de caer en
 * un error de enlace del navegador.</p>
 */
public class FormularioLinea {

	private Long servicioId;
	private Long varianteId;
	private Integer cantidad;
	private Long pesoGramos;
	private Long montoCentavos;
	private String descripcion;
	private Integer cargas;

	public FormularioLinea() {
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

	public Integer getCantidad() {
		return this.cantidad;
	}

	public void setCantidad(Integer cantidad) {
		this.cantidad = cantidad;
	}

	public Long getPesoGramos() {
		return this.pesoGramos;
	}

	public void setPesoGramos(Long pesoGramos) {
		this.pesoGramos = pesoGramos;
	}

	public Long getMontoCentavos() {
		return this.montoCentavos;
	}

	public void setMontoCentavos(Long montoCentavos) {
		this.montoCentavos = montoCentavos;
	}

	public String getDescripcion() {
		return this.descripcion;
	}

	public void setDescripcion(String descripcion) {
		this.descripcion = descripcion;
	}

	public Integer getCargas() {
		return this.cargas;
	}

	public void setCargas(Integer cargas) {
		this.cargas = cargas;
	}

}
