package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

/** JDBC de {@code pago}: SQL explícito, sin UPDATE ni DELETE (V10). */
@Repository
public class JdbcPagoRepository implements PagoRepository {

	private final JdbcClient jdbc;

	public JdbcPagoRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public long insertar(Pago pago) {
		return jdbc.sql("""
				INSERT INTO pago
					(orden_id, monto_centavos, metodo, referencia,
					 recibido_centavos, cambio_centavos, creado_por, creado_at)
				VALUES (:ordenId, :monto, :metodo, :referencia, :recibido, :cambio,
				        :creadoPor, :creadoAt)
				RETURNING id
				""")
			.param("ordenId", pago.ordenId())
			.param("monto", pago.monto().centavos())
			.param("metodo", pago.metodo().name())
			.param("referencia", pago.referencia())
			.param("recibido", pago.recibido() == null ? null : pago.recibido().centavos())
			.param("cambio", pago.cambio() == null ? null : pago.cambio().centavos())
			.param("creadoPor", pago.creadoPor())
			.param("creadoAt", pago.creadoAt().toEpochMilli())
			.query(Long.class)
			.single();
	}

	@Override
	public List<Pago> porOrden(long ordenId) {
		return jdbc.sql("""
				SELECT id, orden_id, monto_centavos, metodo, referencia,
				       recibido_centavos, cambio_centavos, creado_por, creado_at
				FROM pago WHERE orden_id = :ordenId ORDER BY id ASC
				""")
			.param("ordenId", ordenId)
			.query(JdbcPagoRepository::mapear)
			.list();
	}

	@Override
	public long sumaPorOrden(long ordenId) {
		Long suma = jdbc.sql(
				"SELECT COALESCE(SUM(monto_centavos), 0) FROM pago WHERE orden_id = :ordenId")
			.param("ordenId", ordenId)
			.query(Long.class)
			.single();
		return suma == null ? 0 : suma;
	}

	private static Pago mapear(ResultSet rs, int fila) throws SQLException {
		return new Pago(rs.getLong("id"), rs.getLong("orden_id"),
				new Dinero(rs.getLong("monto_centavos")),
				MetodoPago.valueOf(rs.getString("metodo")), rs.getString("referencia"),
				centavosONulo(rs, "recibido_centavos"), centavosONulo(rs, "cambio_centavos"),
				rs.getLong("creado_por"), Instant.ofEpochMilli(rs.getLong("creado_at")));
	}

	private static Dinero centavosONulo(ResultSet rs, String columna) throws SQLException {
		long valor = rs.getLong(columna);
		return rs.wasNull() ? null : new Dinero(valor);
	}
}
