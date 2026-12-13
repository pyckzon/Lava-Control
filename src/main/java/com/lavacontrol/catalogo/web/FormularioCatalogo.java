package com.lavacontrol.catalogo.web;

/**
 * Formulario de alta de un servicio en {@code /catalogo}. Es una clase con
 * setters (no un {@code record}) para que Spring repinte lo capturado cuando
 * hay errores de validación.
 *
 * <p>Los números viajan <strong>como los escribe el administrador</strong>:
 * pesos y kilos. Quien los convierte a centavos y gramos es el controlador,
 * con {@link CapturaPesos}; quien los valida es
 * {@link com.lavacontrol.catalogo.CatalogoService}. Los nombres de campo no
 * mencionan la unidad interna: eso es asunto del dominio, no de la pantalla
 * (reporte UX).</p>
 */
public class FormularioCatalogo {

	private String nombre;
	private String tipo;
	/** Kilos capturados ({@code 5} o {@code 4.750}). */
	private String pesoMinimo = "0";
	/** Pesos capturados ({@code 75} o {@code 75.00}). */
	private String montoMinimo = "0";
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
	 * esta marca, la tarjeta «Revisar» pintaría el formulario del servicio.
	 */
	private boolean varianteNueva;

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

	public String getPesoMinimo() {
		return this.pesoMinimo;
	}

	public void setPesoMinimo(String pesoMinimo) {
		this.pesoMinimo = pesoMinimo;
	}

	public String getMontoMinimo() {
		return this.montoMinimo;
	}

	public void setMontoMinimo(String montoMinimo) {
		this.montoMinimo = montoMinimo;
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
