package com.lavacontrol.clientes.web;

import com.lavacontrol.clientes.Cliente;

/**
 * Formulario de cliente, compartido por el alta de {@code /clientes}, la
 * edición de la ficha y el alta rápida de la captura de la orden.
 *
 * <p>{@code confirmar} viaja solo cuando la pantalla de teléfono duplicado
 * vuelve a enviar el formulario con "Crear de todos modos".</p>
 */
public class FormularioCliente {

	private String nombre;
	private String telefono;
	private String direccion;
	private String notas;
	private boolean confirmar;

	public FormularioCliente() {
	}

	public FormularioCliente(Cliente cliente) {
		this.nombre = cliente.nombre();
		this.telefono = cliente.telefono();
		this.direccion = cliente.direccion();
		this.notas = cliente.notas();
	}

	public String getNombre() {
		return this.nombre;
	}

	public void setNombre(String nombre) {
		this.nombre = nombre;
	}

	public String getTelefono() {
		return this.telefono;
	}

	public void setTelefono(String telefono) {
		this.telefono = telefono;
	}

	public String getDireccion() {
		return this.direccion;
	}

	public void setDireccion(String direccion) {
		this.direccion = direccion;
	}

	public String getNotas() {
		return this.notas;
	}

	public void setNotas(String notas) {
		this.notas = notas;
	}

	public boolean isConfirmar() {
		return this.confirmar;
	}

	public void setConfirmar(boolean confirmar) {
		this.confirmar = confirmar;
	}

}
