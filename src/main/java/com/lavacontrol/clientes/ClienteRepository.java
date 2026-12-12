package com.lavacontrol.clientes;

import java.util.List;
import java.util.Optional;

/**
 * Acceso a la tabla {@code cliente}. Los clientes nunca se borran: solo se
 * desactivan (ADR-047).
 */
public interface ClienteRepository {

	/**
	 * Búsqueda de activos. Cada criterio vacío no participa; con los dos vacíos
	 * no devuelve nada (para listar todo está {@link #todos(int)}).
	 *
	 * @param nombreNormalizado consulta sin acentos ni mayúsculas
	 * @param digitosTelefono   solo dígitos de la consulta
	 */
	List<Cliente> buscar(String nombreNormalizado, String digitosTelefono, int limite);

	/** Lista de activos por nombre, para la pantalla sin búsqueda. */
	List<Cliente> todos(int limite);

	Optional<Cliente> porId(long id);

	/** Coincidencias activas por teléfono normalizado, para avisar del duplicado. */
	List<Cliente> activosPorTelefono(String telefonoNormalizado);

	long insertar(String nombre, String nombreNormalizado, String telefono,
			String telefonoNormalizado, String direccion, String notas, long creadoAt);

	void actualizar(long id, String nombre, String nombreNormalizado, String telefono,
			String telefonoNormalizado, String direccion, String notas, long actualizadoAt);

	void actualizarActivo(long id, boolean activo, long actualizadoAt);

}
