package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.AltaServicio;

/**
 * Formulario de alta de un servicio en {@code /catalogo}. Es una clase con
 * setters (no un {@code record}) para que Spring repinte lo capturado cuando
 * hay errores de validación. Los números viajan como texto: quien los valida es
 * {@link com.lavacontrol.catalogo.CatalogoService}.
 */
public class FormularioCatalogo {

	private String nombre;
	private String tipo;
	private String minimoGramos = "0";
	private String minimoCentavos = "0";
	private String varianteNombre;
	private String variantePrecio;
	private String varianteComision;
	/** Servicio cuya edición falló; {@code null} si el formulario viene del alta. */
	private Long servicioId;
	/** Variante cuya edición falló; {@code null} si no es una variante. */
	private Long varianteId;
	/**
	 * ¿Lo que falló fue el alta de una variante nueva? {@code varianteId} no
	 * basta para saberlo: un alta fallida tampoco tiene identificador y, sin
	 * esta marca, la tarjeta «Corregir» pintaría el formulario del servicio.
	 */
	private boolean varianteNueva;

	public AltaServicio aAlta() {
		return new AltaServicio(this.nombre, this.tipo, this.minimoGramos, this.minimoCentavos,
				this.varianteNombre, this.variantePrecio, this.varianteComision);
	}

	/** ¿El formulario corrige una variante ya existente? */
	public boolean isVarianteExistente() {
		return this.varianteId != null;
	}

	/** ¿El formulario corrige el alta de una variante nueva? */
	public boolean isVarianteNueva() {
		return this.varianteNueva;
	}

	public void setVarianteNueva(boolean varianteNueva) {
		this.varianteNueva = varianteNueva;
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

	public String getNombre() {
		return this.nombre;
	}

	public void setNombre(String nombre) {
		this.nombre = nombre;
	}

	public String getTipo() {
		return this.tipo;
	}

	public void setTipo(String tipo) {
		this.tipo = tipo;
	}

	public String getMinimoGramos() {
		return this.minimoGramos;
	}

	public void setMinimoGramos(String minimoGramos) {
		this.minimoGramos = minimoGramos;
	}

	public String getMinimoCentavos() {
		return this.minimoCentavos;
	}

	public void setMinimoCentavos(String minimoCentavos) {
		this.minimoCentavos = minimoCentavos;
	}

	public String getVarianteNombre() {
		return this.varianteNombre;
	}

	public void setVarianteNombre(String varianteNombre) {
		this.varianteNombre = varianteNombre;
	}

	public String getVariantePrecio() {
		return this.variantePrecio;
	}

	public void setVariantePrecio(String variantePrecio) {
		this.variantePrecio = variantePrecio;
	}

	public String getVarianteComision() {
		return this.varianteComision;
	}

	public void setVarianteComision(String varianteComision) {
		this.varianteComision = varianteComision;
	}

}
