package com.lavacontrol.negocio;

/**
 * Identidad del negocio capturada en la configuración inicial (ADR-045):
 * nombre, dirección, teléfono y lema. Es dato del dueño, no configuración
 * del sistema, así que no vive en {@code application.yaml} ni en el código.
 *
 * @param nombre   nombre comercial; obligatorio
 * @param direccion dirección postal; obligatoria
 * @param telefono teléfono de contacto; obligatorio
 * @param lema     eslogan opcional; puede ser {@code null} o vacío
 */
public record DatosNegocio(String nombre, String direccion, String telefono, String lema) {

	/** Versión con cada campo recortado y sin nulos en el lema. */
	public DatosNegocio recortados() {
		return new DatosNegocio(recortar(nombre), recortar(direccion), recortar(telefono),
				recortar(lema));
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

}
