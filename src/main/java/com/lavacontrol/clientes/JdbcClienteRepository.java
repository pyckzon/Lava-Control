package com.lavacontrol.clientes;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio JDBC de clientes: SQL explícito con {@link JdbcClient}, sin ORM.
 *
 * <p>La búsqueda filtra siempre por {@code activo = 1}: un cliente desactivado
 * no debe aparecer en el mostrador. El nombre se compara contra
 * {@code nombre_normalizado} y el teléfono contra {@code telefono_normalizado},
 * que la aplicación mantiene (V5).</p>
 */
@Repository
public class JdbcClienteRepository implements ClienteRepository {

	private static final String COLUMNAS = """
			id, nombre, telefono, telefono_normalizado, nombre_normalizado,
			direccion, notas, frecuente, activo""";

	private static final RowMapper<Cliente> MAPEADOR = JdbcClienteRepository::mapear;

	private final JdbcClient jdbc;

	public JdbcClienteRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<Cliente> buscar(String nombreNormalizado, String digitosTelefono, int limite) {
		// `instr()` compara literal: un `%` o `_` tecleado en el mostrador no
		// actúa como comodín (ADR-048). Criterio vacío no participa.
		return jdbc.sql("""
				SELECT %s FROM cliente
				WHERE activo = 1
				  AND (
				        (:nombre <> '' AND instr(nombre_normalizado, :nombre) > 0)
				     OR (:digitos <> '' AND instr(telefono_normalizado, :digitos) > 0)
				  )
				ORDER BY nombre_normalizado, id
				LIMIT :limite
				""".formatted(COLUMNAS))
			.param("nombre", texto(nombreNormalizado))
			.param("digitos", texto(digitosTelefono))
			.param("limite", limite)
			.query(MAPEADOR)
			.list();
	}

	@Override
	public List<Cliente> todos(int limite) {
		return jdbc.sql("""
				SELECT %s FROM cliente
				WHERE activo = 1
				ORDER BY nombre_normalizado, id
				LIMIT :limite
				""".formatted(COLUMNAS))
			.param("limite", limite)
			.query(MAPEADOR)
			.list();
	}

	@Override
	public Optional<Cliente> porId(long id) {
		return jdbc.sql("""
				SELECT %s FROM cliente WHERE id = :id
				""".formatted(COLUMNAS))
			.param("id", id)
			.query(MAPEADOR)
			.optional();
	}

	@Override
	public List<Cliente> activosPorTelefono(String telefonoNormalizado) {
		return jdbc.sql("""
				SELECT %s FROM cliente
				WHERE activo = 1 AND telefono_normalizado = :telefono
				ORDER BY nombre_normalizado, id
				""".formatted(COLUMNAS))
			.param("telefono", texto(telefonoNormalizado))
			.query(MAPEADOR)
			.list();
	}

	@Override
	public long insertar(String nombre, String nombreNormalizado, String telefono,
			String telefonoNormalizado, String direccion, String notas, long creadoAt) {
		return jdbc.sql("""
				INSERT INTO cliente
					(nombre, nombre_normalizado, telefono, telefono_normalizado,
					 direccion, notas, frecuente, activo, creado_at, actualizado_at)
				VALUES
					(:nombre, :nombreNormalizado, :telefono, :telefonoNormalizado,
					 :direccion, :notas, 0, 1, :ahora, :ahora)
				RETURNING id
				""")
			.param("nombre", nombre)
			.param("nombreNormalizado", nombreNormalizado)
			.param("telefono", telefono)
			.param("telefonoNormalizado", telefonoNormalizado)
			.param("direccion", direccion)
			.param("notas", notas)
			.param("ahora", creadoAt)
			.query(Long.class)
			.single();
	}

	@Override
	public void actualizar(long id, String nombre, String nombreNormalizado, String telefono,
			String telefonoNormalizado, String direccion, String notas, long actualizadoAt) {
		jdbc.sql("""
				UPDATE cliente
				SET nombre = :nombre, nombre_normalizado = :nombreNormalizado,
					telefono = :telefono, telefono_normalizado = :telefonoNormalizado,
					direccion = :direccion, notas = :notas, actualizado_at = :ahora
				WHERE id = :id
				""")
			.param("id", id)
			.param("nombre", nombre)
			.param("nombreNormalizado", nombreNormalizado)
			.param("telefono", telefono)
			.param("telefonoNormalizado", telefonoNormalizado)
			.param("direccion", direccion)
			.param("notas", notas)
			.param("ahora", actualizadoAt)
			.update();
	}

	@Override
	public void actualizarActivo(long id, boolean activo, long actualizadoAt) {
		jdbc.sql("""
				UPDATE cliente SET activo = :activo, actualizado_at = :ahora WHERE id = :id
				""")
			.param("id", id)
			.param("activo", activo ? 1 : 0)
			.param("ahora", actualizadoAt)
			.update();
	}

	private static Cliente mapear(ResultSet rs, int fila) {
		try {
			return new Cliente(
					rs.getLong("id"),
					rs.getString("nombre"),
					rs.getString("telefono"),
					rs.getString("telefono_normalizado"),
					rs.getString("nombre_normalizado"),
					rs.getString("direccion"),
					rs.getString("notas"),
					rs.getInt("frecuente") == 1,
					rs.getInt("activo") == 1);
		}
		catch (java.sql.SQLException e) {
			throw new IllegalStateException("No se pudo leer el cliente de la fila " + fila, e);
		}
	}

	private static String texto(String valor) {
		return valor == null ? "" : valor;
	}

}
