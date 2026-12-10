package com.lavacontrol.identity.web;

/**
 * Objeto de formulario para altas y reset de contraseña: username, contraseña,
 * confirmación, nombre y rol (en texto; el controlador lo convierte a
 * {@link com.lavacontrol.identity.Rol}).
 */
public class FormularioCredenciales {

	private String username;
	private String password;
	private String confirmacion;
	private String nombre;
	private String rol;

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

	public String getRol() {
		return this.rol;
	}

	public void setRol(String rol) {
		this.rol = rol;
	}

}
