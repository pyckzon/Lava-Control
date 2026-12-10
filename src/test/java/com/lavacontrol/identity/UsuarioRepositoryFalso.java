package com.lavacontrol.identity;

import org.springframework.dao.DuplicateKeyException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Doble sin base de datos de {@link UsuarioRepository} para las pruebas de unidad
 * del servicio de usuarios. Reproduce las reglas que importan a la lógica de
 * negocio: unicidad de {@code username} sin distinguir mayúsculas y
 * recuento de administradores activos.
 */
public class UsuarioRepositoryFalso implements UsuarioRepository {

	private final List<Usuario> usuarios = new ArrayList<>();
	private long siguienteId = 1;
	private int actualizacionesDeRol;

	/** Fija el id que se asignará a la siguiente inserción. */
	public void fijarSiguienteId(long id) {
		this.siguienteId = id;
	}

	public List<Usuario> todosEnBase() {
		return List.copyOf(usuarios);
	}

	@Override
	public Optional<Usuario> porUsername(String username) {
		return usuarios.stream()
			.filter(u -> u.username().equalsIgnoreCase(username))
			.findFirst();
	}

	@Override
	public Optional<Usuario> porId(long id) {
		return usuarios.stream().filter(u -> u.id() == id).findFirst();
	}

	@Override
	public List<Usuario> todos() {
		return usuarios.stream()
			.sorted(Comparator.comparing(Usuario::nombre).thenComparingLong(Usuario::id))
			.toList();
	}

	@Override
	public long contarTodos() {
		return usuarios.size();
	}

	@Override
	public long contarAdministradoresActivos() {
		return usuarios.stream()
			.filter(u -> u.rol() == Rol.ADMINISTRADOR && u.activo())
			.count();
	}

	@Override
	public Optional<Long> insertarPrimerAdmin(String username, String passwordHash,
			String nombre, Instant ahora) {
		if (!usuarios.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(insertar(username, passwordHash, nombre, Rol.ADMINISTRADOR, true, ahora));
	}

	@Override
	public long insertar(String username, String passwordHash, String nombre, Rol rol,
			boolean activo, Instant ahora) {
		if (porUsername(username).isPresent()) {
			throw new DuplicateKeyException("usuario.username duplicado");
		}
		long id = siguienteId++;
		usuarios.add(new Usuario(id, username, passwordHash, nombre, rol, activo, ahora, ahora));
		return id;
	}

	@Override
	public void actualizarPassword(long id, String passwordHash, Instant ahora) {
		reemplazar(id, u -> new Usuario(u.id(), u.username(), passwordHash, u.nombre(), u.rol(),
				u.activo(), u.creadoAt(), ahora));
	}

	@Override
	public void actualizarRol(long id, Rol rol, Instant ahora) {
		actualizacionesDeRol++;
		reemplazar(id, u -> new Usuario(u.id(), u.username(), u.passwordHash(), u.nombre(), rol,
				u.activo(), u.creadoAt(), ahora));
	}

	/** Cuántas veces se escribió un rol: sirve para probar el no-op del mismo rol. */
	public int actualizacionesDeRol() {
		return actualizacionesDeRol;
	}

	@Override
	public void desactivar(long id, Instant ahora) {
		reemplazar(id, u -> new Usuario(u.id(), u.username(), u.passwordHash(), u.nombre(),
				u.rol(), false, u.creadoAt(), ahora));
	}

	private void reemplazar(long id, java.util.function.UnaryOperator<Usuario> transformacion) {
		for (int i = 0; i < usuarios.size(); i++) {
			if (usuarios.get(i).id() == id) {
				usuarios.set(i, transformacion.apply(usuarios.get(i)));
				return;
			}
		}
		throw new IllegalStateException("no existe el usuario id=" + id);
	}

}
