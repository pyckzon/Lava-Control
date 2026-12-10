package com.lavacontrol.identity;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio JDBC de {@code usuario}. SQL explícito con {@link JdbcClient};
 * sin ORM.
 */
@Repository
public class JdbcUsuarioRepository implements UsuarioRepository {

	private static final String COLUMNAS = """
			id, username, password_hash, nombre, rol, activo, creado_at, actualizado_at""";

	private static final RowMapper<Usuario> MAPEADOR = (rs, fila) -> new Usuario(
			rs.getLong("id"),
			rs.getString("username"),
			rs.getString("password_hash"),
			rs.getString("nombre"),
			Rol.valueOf(rs.getString("rol")),
			rs.getInt("activo") == 1,
			Instant.ofEpochMilli(rs.getLong("creado_at")),
			Instant.ofEpochMilli(rs.getLong("actualizado_at")));

	private final JdbcClient jdbc;

	public JdbcUsuarioRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	// La comparación usa el COLLATE NOCASE de la columna username.
	@Override
	public Optional<Usuario> porUsername(String username) {
		return jdbc.sql("""
				SELECT %s FROM usuario WHERE username = :username
				""".formatted(COLUMNAS))
			.param("username", username)
			.query(MAPEADOR)
			.optional();
	}

	@Override
	public Optional<Usuario> porId(long id) {
		return jdbc.sql("""
				SELECT %s FROM usuario WHERE id = :id
				""".formatted(COLUMNAS))
			.param("id", id)
			.query(MAPEADOR)
			.optional();
	}

	@Override
	public List<Usuario> todos() {
		return jdbc.sql("""
				SELECT %s FROM usuario ORDER BY nombre, id
				""".formatted(COLUMNAS))
			.query(MAPEADOR)
			.list();
	}

	@Override
	public long contarTodos() {
		return jdbc.sql("SELECT COUNT(*) FROM usuario").query(Long.class).single();
	}

	@Override
	public long contarAdministradoresActivos() {
		return jdbc.sql("""
				SELECT COUNT(*) FROM usuario
				WHERE rol = 'ADMINISTRADOR' AND activo = 1
				""").query(Long.class).single();
	}

	@Override
	public Optional<Long> insertarPrimerAdmin(String username, String passwordHash, String nombre,
			Instant ahora) {
		return jdbc.sql("""
				INSERT INTO usuario
					(username, password_hash, nombre, rol, activo, creado_at, actualizado_at)
				SELECT :username, :passwordHash, :nombre, 'ADMINISTRADOR', 1, :ahora, :ahora
				WHERE NOT EXISTS (SELECT 1 FROM usuario)
				RETURNING id
				""")
			.param("username", username)
			.param("passwordHash", passwordHash)
			.param("nombre", nombre)
			.param("ahora", ahora.toEpochMilli())
			.query(Long.class)
			.optional();
	}

	@Override
	public long insertar(String username, String passwordHash, String nombre, Rol rol,
			boolean activo, Instant ahora) {
		try {
			return jdbc.sql("""
					INSERT INTO usuario
						(username, password_hash, nombre, rol, activo, creado_at, actualizado_at)
					VALUES (:username, :passwordHash, :nombre, :rol, :activo, :ahora, :ahora)
					RETURNING id
					""")
				.param("username", username)
				.param("passwordHash", passwordHash)
				.param("nombre", nombre)
				.param("rol", rol.name())
				.param("activo", activo ? 1 : 0)
				.param("ahora", ahora.toEpochMilli())
				.query(Long.class)
				.single();
		}
		catch (UncategorizedSQLException e) {
			// SQLite devuelve el código 19 sin traducir; el servicio necesita
			// DuplicateKeyException para responder 409 en la carrera de alta.
			if (esUsernameDuplicado(e)) {
				throw new DuplicateKeyException("usuario.username duplicado", e);
			}
			throw e;
		}
	}

	private static boolean esUsernameDuplicado(UncategorizedSQLException e) {
		SQLException causa = e.getSQLException();
		return causa != null && causa.getMessage() != null
				&& causa.getMessage().contains("UNIQUE constraint failed: usuario.username");
	}

	@Override
	public void actualizarPassword(long id, String passwordHash, Instant ahora) {
		jdbc.sql("""
				UPDATE usuario SET password_hash = :passwordHash, actualizado_at = :ahora
				WHERE id = :id
				""")
			.param("id", id)
			.param("passwordHash", passwordHash)
			.param("ahora", ahora.toEpochMilli())
			.update();
	}

	@Override
	public void actualizarRol(long id, Rol rol, Instant ahora) {
		jdbc.sql("""
				UPDATE usuario SET rol = :rol, actualizado_at = :ahora
				WHERE id = :id
				""")
			.param("id", id)
			.param("rol", rol.name())
			.param("ahora", ahora.toEpochMilli())
			.update();
	}

	@Override
	public void desactivar(long id, Instant ahora) {
		jdbc.sql("""
				UPDATE usuario SET activo = 0, actualizado_at = :ahora
				WHERE id = :id
				""")
			.param("id", id)
			.param("ahora", ahora.toEpochMilli())
			.update();
	}

}
