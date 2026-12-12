package com.lavacontrol.clientes;

/**
 * Cliente del negocio (spec §5.5). Guarda el teléfono tal como se capturó,
 * para imprimirlo, y dos versiones normalizadas para buscar: el nombre sin
 * acentos y el teléfono solo con dígitos.
 *
 * <p>No se borran: se desactivan. Un cliente inactivo desaparece de la búsqueda
 * pero sus órdenes lo siguen mostrando.</p>
 */
public record Cliente(
		long id,
		String nombre,
		String telefono,
		String telefonoNormalizado,
		String nombreNormalizado,
		String direccion,
		String notas,
		boolean frecuente,
		boolean activo) {

}
