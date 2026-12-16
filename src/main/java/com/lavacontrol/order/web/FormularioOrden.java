package com.lavacontrol.order.web;

import java.util.ArrayList;
import java.util.List;

/**
 * Formulario de la nota (UX §4, ADR-055): cliente, fecha de entrega, el
 * domicilio adjunto y <strong>las filas de la nota como estado del
 * formulario</strong> —cada fila viaja con sus campos reales
 * ({@code lineas[0].servicioId}…)—. No hay línea «en curso»: lo que se
 * teclea en las celdas es lo que se guarda o lo que se marca inválido, y
 * los botones agregan filas contra {@code /ordenes/vista-previa}.
 *
 * <p>Los totales nunca viajan en el formulario: los calcula el servidor con
 * {@code CalculadoraOrden} en cada vista previa y al guardar.</p>
 *
 * <p>Los campos numéricos viajan como texto —kilos y pesos— y los convierte
 * {@link NotaBotones} con {@code shared.web.Captura}; el nombre del campo se
 * conserva ({@code pesoGramos}, {@code montoCentavos}) por contrato con lo
 * que ya guardan las pruebas y el dominio.</p>
 */
public class FormularioOrden {

	private Long clienteId;
	/** Fecha de entrega en ISO {@code yyyy-MM-dd}; vacío = sin fecha. */
	private String fechaEntrega;
	/**
	 * Domicilio adjunto a la orden en km de ida (ADR-055): el valor que ya
	 * se agregó; viaja oculto en la nota para que cada repinto lo conserve.
	 */
	private String domicilioKm = "";
	/** Km tecleados en el panel, aún no agregados (ADR-055). */
	private String km = "";

	/** Modo de entrega elegido en el panel: COMPLETO / SOLO_ENTREGA (ADR-056). */
	private String domicilioModo = "";
	/** Pago capturado ahora, en pesos como texto (Fase 2): vacío/0 = sin pago. */
	private String pagoMonto = "";
	private String pagoMetodo = "";
	private String pagoReferencia = "";
	/** Monto recibido en efectivo, en pesos como texto (para el cambio). */
	private String pagoRecibido = "";
	private List<FormularioLinea> lineas = new ArrayList<>();

	public FormularioOrden() {
	}

	public Long getClienteId() {
		return this.clienteId;
	}

	public void setClienteId(Long clienteId) {
		this.clienteId = clienteId;
	}

	public String getFechaEntrega() {
		return this.fechaEntrega;
	}

	public void setFechaEntrega(String fechaEntrega) {
		this.fechaEntrega = fechaEntrega;
	}

	public String getDomicilioKm() {
		return this.domicilioKm;
	}

	public void setDomicilioKm(String domicilioKm) {
		this.domicilioKm = domicilioKm == null ? "" : domicilioKm;
	}

	public String getKm() {
		return this.km;
	}

	public void setKm(String km) {
		this.km = km == null ? "" : km;
	}

	public String getDomicilioModo() {
		return this.domicilioModo;
	}

	public void setDomicilioModo(String domicilioModo) {
		this.domicilioModo = domicilioModo == null ? "" : domicilioModo;
	}

	public String getPagoMonto() {
		return this.pagoMonto;
	}

	public void setPagoMonto(String pagoMonto) {
		this.pagoMonto = pagoMonto == null ? "" : pagoMonto;
	}

	public String getPagoMetodo() {
		return this.pagoMetodo;
	}

	public void setPagoMetodo(String pagoMetodo) {
		this.pagoMetodo = pagoMetodo == null ? "" : pagoMetodo;
	}

	public String getPagoReferencia() {
		return this.pagoReferencia;
	}

	public void setPagoReferencia(String pagoReferencia) {
		this.pagoReferencia = pagoReferencia == null ? "" : pagoReferencia;
	}

	public String getPagoRecibido() {
		return this.pagoRecibido;
	}

	public void setPagoRecibido(String pagoRecibido) {
		this.pagoRecibido = pagoRecibido == null ? "" : pagoRecibido;
	}

	public List<FormularioLinea> getLineas() {
		return this.lineas;
	}

	public void setLineas(List<FormularioLinea> lineas) {
		this.lineas = lineas == null ? new ArrayList<>() : lineas;
	}

}
