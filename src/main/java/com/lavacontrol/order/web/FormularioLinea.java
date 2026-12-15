package com.lavacontrol.order.web;

/**
 * Fila de la nota, como campo indexado del formulario
 * ({@code lineas[0].servicioId}…). Los identificadores viajan como ocultos
 * dentro de la fila y las capturas como campos visibles de esa misma fila.
 *
 * <p>Los campos numéricos son <strong>texto</strong> porque se capturan en la
 * unidad de la pantalla —kilos en «Cant.», pesos en «P. Unit»— y los convierte
 * {@link NotaBotones} con {@code shared.web.Captura}. El nombre de cada campo
 * ({@code pesoGramos}, {@code montoCentavos}) se conserva por contrato con el
 * dominio.</p>
 *
 * <p>Los campos son envoltorios y no primitivos: un POST artesanal sin un
 * campo deja {@code null} y la regla de dominio lo rechaza, en vez de caer en
 * un error de enlace del navegador.</p>
 */
public class FormularioLinea {

	private String servicioId;
	private String varianteId;
	private String cantidad;
	private String pesoGramos;
	private String montoCentavos;
	private String descripcion;
	private String cargas;

	/**
	 * Marca «Aún no lo peso» (ADR-056): solo el servicio {@code SECADO} la
	 * admite; con ella la línea entra con peso 0 y subtotal 0 hasta que se
	 * capturen los kilos.
	 */
	private boolean pendiente;

	public FormularioLinea() {
	}

	public String getServicioId() {
		return this.servicioId;
	}

	public void setServicioId(String servicioId) {
		this.servicioId = servicioId;
	}

	public String getVarianteId() {
		return this.varianteId;
	}

	public void setVarianteId(String varianteId) {
		this.varianteId = varianteId;
	}

	public String getCantidad() {
		return this.cantidad;
	}

	public void setCantidad(String cantidad) {
		this.cantidad = cantidad;
	}

	/** Peso capturado en kilos (la columna «Cant.» de los servicios por kilo). */
	public String getPesoGramos() {
		return this.pesoGramos;
	}

	public void setPesoGramos(String pesoGramos) {
		this.pesoGramos = pesoGramos;
	}

	/** Monto capturado en pesos (la columna «P. Unit» de la costura). */
	public String getMontoCentavos() {
		return this.montoCentavos;
	}

	public void setMontoCentavos(String montoCentavos) {
		this.montoCentavos = montoCentavos;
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

	public boolean isPendiente() {
		return this.pendiente;
	}

	public void setPendiente(boolean pendiente) {
		this.pendiente = pendiente;
	}

}
