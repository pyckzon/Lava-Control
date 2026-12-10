package com.lavacontrol.negocio;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

/**
 * Repositorio JDBC de {@code negocio}: SQL explícito con {@link JdbcClient},
 * sin ORM. La tabla tiene una única fila ({@code id = 1}), así que guardar es
 * siempre un upsert (ADR-045).
 */
@Repository
public class JdbcNegocioRepository implements NegocioRepository {

	private static final RowMapper<DatosNegocio> MAPEADOR = (rs, fila) -> new DatosNegocio(
			rs.getString("nombre"),
			rs.getString("direccion"),
			rs.getString("telefono"),
			rs.getString("lema"));

	private final JdbcClient jdbc;

	public JdbcNegocioRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Optional<DatosNegocio> actual() {
		return jdbc.sql("SELECT nombre, direccion, telefono, lema FROM negocio WHERE id = 1")
			.query(MAPEADOR)
			.optional();
	}

	@Override
	public void guardar(DatosNegocio datos, Instant ahora) {
		jdbc.sql("""
				INSERT INTO negocio (id, nombre, direccion, telefono, lema, actualizado_at)
				VALUES (1, :nombre, :direccion, :telefono, :lema, :ahora)
				ON CONFLICT(id) DO UPDATE SET
					nombre         = excluded.nombre,
					direccion      = excluded.direccion,
					telefono       = excluded.telefono,
					lema           = excluded.lema,
					actualizado_at = excluded.actualizado_at
				""")
			.param("nombre", datos.nombre())
			.param("direccion", datos.direccion())
			.param("telefono", datos.telefono())
			.param("lema", datos.lema())
			.param("ahora", ahora.toEpochMilli())
			.update();
	}

}
