package com.lavacontrol.catalogo;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repositorio JDBC de los tramos: SQL explícito con {@link JdbcClient}, sin
 * ORM y sin concatenar valores en la consulta.
 */
@Repository
public class JdbcTramoRepository implements TramoRepository {

	private static final String COLUMNAS = """
			id, servicio_id, desde, hasta, precio_total_centavos, activo, orden""";

	private static final RowMapper<Tramo> MAPEADOR = (rs, fila) -> new Tramo(
			rs.getLong("id"),
			rs.getLong("servicio_id"),
			rs.getInt("desde"),
			rs.getInt("hasta"),
			rs.getLong("precio_total_centavos"),
			rs.getInt("activo") == 1,
			rs.getInt("orden"));

	private final JdbcClient jdbc;

	public JdbcTramoRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public List<Tramo> listarPorServicio(long servicioId) {
		return jdbc.sql("""
				SELECT %s FROM servicio_tramo WHERE servicio_id = :servicio ORDER BY desde
				""".formatted(COLUMNAS))
			.param("servicio", servicioId)
			.query(MAPEADOR)
			.list();
	}

	@Override
	public List<Tramo> listarTodos() {
		return jdbc.sql("""
				SELECT %s FROM servicio_tramo ORDER BY servicio_id, desde
				""".formatted(COLUMNAS))
			.query(MAPEADOR)
			.list();
	}

	@Override
	public long insertar(long servicioId, int desde, int hasta, long precioTotalCentavos,
			int orden) {
		return jdbc.sql("""
				INSERT INTO servicio_tramo
					(servicio_id, desde, hasta, precio_total_centavos, activo, orden)
				VALUES (:servicio, :desde, :hasta, :precio, 1, :orden)
				RETURNING id
				""")
			.param("servicio", servicioId)
			.param("desde", desde)
			.param("hasta", hasta)
			.param("precio", precioTotalCentavos)
			.param("orden", orden)
			.query(Long.class)
			.single();
	}

	@Override
	public void actualizar(long id, int desde, int hasta, long precioTotalCentavos, int orden) {
		jdbc.sql("""
				UPDATE servicio_tramo
				SET desde = :desde, hasta = :hasta, precio_total_centavos = :precio,
					activo = 1, orden = :orden
				WHERE id = :id
				""")
			.param("id", id)
			.param("desde", desde)
			.param("hasta", hasta)
			.param("precio", precioTotalCentavos)
			.param("orden", orden)
			.update();
	}

	@Override
	public void desactivar(long id) {
		jdbc.sql("UPDATE servicio_tramo SET activo = 0 WHERE id = :id")
			.param("id", id)
			.update();
	}

}
