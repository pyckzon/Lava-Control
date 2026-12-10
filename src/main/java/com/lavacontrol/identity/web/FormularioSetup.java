package com.lavacontrol.identity.web;

/**
 * Formulario de la configuración inicial (ADR-045): dos bloques en una sola
 * petición, la identidad del negocio y el primer administrador. Los errores de
 * ambos bloques se pintan juntos en la misma pantalla.
 */
public class FormularioSetup {

	private String nombreNegocio;
	private String direccion;
	private String telefono;
	private String lema;
	private String username;
	private String password;
	private String confirmacion;
	private String nombre;

	public FormularioSetup() {
	}

	/** Precarga solo el bloque de negocio (usado por {@code /negocio}). */
	public FormularioSetup(String nombreNegocio, String direccion, String telefono, String lema) {
		this.nombreNegocio = nombreNegocio;
		this.direccion = direccion;
		this.telefono = telefono;
		this.lema = lema;
	}

	public String getNombreNegocio() {
		return this.nombreNegocio;
	}

	public void setNombreNegocio(String nombreNegocio) {
		this.nombreNegocio = nombreNegocio;
	}

	public String getDireccion() {
		return this.direccion;
	}

	public void setDireccion(String direccion) {
		this.direccion = direccion;
	}

	public String getTelefono() {
		return this.telefono;
	}

	public void setTelefono(String telefono) {
		this.telefono = telefono;
	}

	public String getLema() {
		return this.lema;
	}

	public void setLema(String lema) {
		this.lema = lema;
	}

	public String getUsername() {
		return this.username;
	}

	public void setUsername(String username) {
		this.username = username;
	}

	public String getPassword() {
		return this.password;
	}

	public void setPassword(String password) {
		this.password = password;
	}

	public String getConfirmacion() {
		return this.confirmacion;
	}

	public void setConfirmacion(String confirmacion) {
		this.confirmacion = confirmacion;
	}

	public String getNombre() {
		return this.nombre;
	}

	public void setNombre(String nombre) {
		this.nombre = nombre;
	}

}
