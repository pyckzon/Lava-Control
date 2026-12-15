package com.lavacontrol.clientes;

import com.lavacontrol.shared.Telefono;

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

	/**
	 * ¿Tiene los datos que la entrega a domicilio exige (ADR-058)? Dirección
	 * no vacía y teléfono exactamente de10 dígitos: con menos, el panel de
	 * domicilio pide completarlos antes de calcular el costo.
	 */
	public boolean listoParaDomicilio() {
		return direccion != null && !direccion.isBlank() && Telefono.exactosDiez(telefono);
	}

}
