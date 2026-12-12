package com.lavacontrol.clientes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Doble en memoria de {@link ClienteRepository}: filtra por activo, busca por
 * nombre normalizado y dígitos del teléfono, y conserva nada más lo que las
 * reglas de {@link ClienteService} necesitan comprobar.
 */
public class ClienteRepositoryFalso implements ClienteRepository {

	private final Map<Long, Cliente> filas = new LinkedHashMap<>();
	private long ultimoId;
	private int insertados;

	/** Siembra un cliente ya existente; el nombre se normaliza como en la app. */
	public Cliente sembrar(long id, String nombre, String telefono, boolean activo) {
		Cliente cliente = new Cliente(id, nombre, telefono, ClienteService.soloDigitos(telefono),
				ClienteService.normalizarNombre(nombre), "", "", false, activo);
		filas.put(id, cliente);
		ultimoId = Math.max(ultimoId, id);
		return cliente;
	}

	/** Cuántas altas se pidieron (aunque luego se rechazaran más arriba). */
	public int insertados() {
		return insertados;
	}

	/** Cuántos clientes (activos o no) comparten ese teléfono normalizado. */
	public int insercionesPorTelefono(String telefonoNormalizado) {
		return (int) filas.values().stream()
			.filter(c -> c.telefonoNormalizado().equals(telefonoNormalizado))
			.count();
	}

	@Override
	public List<Cliente> buscar(String nombreNormalizado, String digitosTelefono, int limite) {
		String nombre = texto(nombreNormalizado);
		String digitos = texto(digitosTelefono);
		List<Cliente> encontrados = new ArrayList<>();
		for (Cliente cliente : filas.values()) {
			if (!cliente.activo()) {
				continue;
			}
			boolean porNombre = !nombre.isEmpty()
					&& cliente.nombreNormalizado().contains(nombre);
			boolean porTelefono = !digitos.isEmpty()
					&& cliente.telefonoNormalizado().contains(digitos);
			if (porNombre || porTelefono) {
				encontrados.add(cliente);
			}
		}
		return encontrados.stream().limit(limite).toList();
	}

	@Override
	public List<Cliente> todos(int limite) {
		return filas.values().stream().filter(Cliente::activo).limit(limite).toList();
	}

	@Override
	public Optional<Cliente> porId(long id) {
		return Optional.ofNullable(filas.get(id));
	}

	@Override
	public List<Cliente> activosPorTelefono(String telefonoNormalizado) {
		return filas.values().stream()
			.filter(c -> c.activo() && c.telefonoNormalizado().equals(telefonoNormalizado))
			.toList();
	}

	@Override
	public long insertar(String nombre, String nombreNormalizado, String telefono,
			String telefonoNormalizado, String direccion, String notas, long creadoAt) {
		insertados++;
		long id = ++ultimoId;
		filas.put(id, new Cliente(id, nombre, telefono, telefonoNormalizado, nombreNormalizado,
				direccion, notas, false, true));
		return id;
	}

	@Override
	public void actualizar(long id, String nombre, String nombreNormalizado, String telefono,
			String telefonoNormalizado, String direccion, String notas, long actualizadoAt) {
		Cliente actual = filas.get(id);
		filas.put(id, new Cliente(id, nombre, telefono, telefonoNormalizado, nombreNormalizado,
				direccion, notas, actual.frecuente(), actual.activo()));
	}

	@Override
	public void actualizarActivo(long id, boolean activo, long actualizadoAt) {
		Cliente actual = filas.get(id);
		filas.put(id, new Cliente(id, actual.nombre(), actual.telefono(),
				actual.telefonoNormalizado(), actual.nombreNormalizado(), actual.direccion(),
				actual.notas(), actual.frecuente(), activo));
	}

	private static String texto(String valor) {
		return valor == null ? "" : valor;
	}

}
