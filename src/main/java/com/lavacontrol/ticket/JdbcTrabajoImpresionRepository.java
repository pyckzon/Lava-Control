package com.lavacontrol.ticket;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio JDBC de {@code ticket_impresion} (spec §11.4): SQL explícito
 * con {@link JdbcClient}, sin ORM. El alta de originales usa
 * {@code INSERT … WHERE NOT EXISTS} para ser idempotente y dejar que el
 * índice {@code ux_ticket_original} sea la garantía final.
 */
@Repository
public class JdbcTrabajoImpresionRepository implements TrabajoImpresionRepository {

	private static final String COLUMNAS = """
			id, orden_id, copia, estado, intentos, claimado_at, impreso_at,
			usuario_id, reimpresion_de, creado_at""";

	private static final RowMapper<TrabajoImpresion> MAPEADOR = (rs, numeroDeFila) -> mapear(rs);

	private final JdbcClient jdbc;

	public JdbcTrabajoImpresionRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insertarOriginales(long ordenId, long usuarioId, long creadoAt) {
		jdbc.sql("""
				INSERT INTO ticket_impresion
					(orden_id, copia, estado, intentos, usuario_id, creado_at)
				SELECT :ordenId, c.copia, 'PENDIENTE', 0, :usuarioId, :creadoAt
				FROM (SELECT 'CLIENTE' AS copia
				      UNION ALL SELECT 'CONTROL'
				      UNION ALL SELECT 'CANASTA') AS c
				WHERE NOT EXISTS (
					SELECT 1 FROM ticket_impresion t
					WHERE t.orden_id = :ordenId AND t.copia = c.copia
					  AND t.reimpresion_de IS NULL)
				""")
			.param("ordenId", ordenId)
			.param("usuarioId", usuarioId)
			.param("creadoAt", creadoAt)
			.update();
	}

	@Override
	public long insertarReimpresion(long ordenId, TicketCopy copia, long reimpresionDe,
			long usuarioId, long creadoAt) {
		return jdbc.sql("""
				INSERT INTO ticket_impresion
					(orden_id, copia, estado, intentos, usuario_id, reimpresion_de, creado_at)
				VALUES (:ordenId, :copia, 'PENDIENTE', 0, :usuarioId, :reimpresionDe, :creadoAt)
				RETURNING id
				""")
			.param("ordenId", ordenId)
			.param("copia", copia.name())
			.param("usuarioId", usuarioId)
			.param("reimpresionDe", reimpresionDe)
			.param("creadoAt", creadoAt)
			.query(Long.class)
			.single();
	}

	@Override
	public List<TrabajoImpresion> pendientes() {
		return jdbc.sql("""
				SELECT %s FROM ticket_impresion
				WHERE estado = 'PENDIENTE'
				ORDER BY id
				""".formatted(COLUMNAS))
			.query(MAPEADOR)
			.list();
	}

	@Override
	public int reclamar(long id, long claimadoAt) {
		return jdbc.sql("""
				UPDATE ticket_impresion
				SET estado = 'EN_PROCESO', claimado_at = :claimadoAt,
				    intentos = intentos + 1
				WHERE id = :id AND estado = 'PENDIENTE'
				""")
			.param("id", id)
			.param("claimadoAt", claimadoAt)
			.update();
	}

	@Override
	public int marcarImpreso(long id, long impresoAt) {
		return jdbc.sql("""
				UPDATE ticket_impresion
				SET estado = 'IMPRESO', impreso_at = :impresoAt
				WHERE id = :id AND estado = 'EN_PROCESO'
				""")
			.param("id", id)
			.param("impresoAt", impresoAt)
			.update();
	}

	@Override
	public int marcarFallido(long id) {
		return jdbc.sql("""
				UPDATE ticket_impresion
				SET estado = 'FALLIDO'
				WHERE id = :id AND estado = 'EN_PROCESO'
				""")
			.param("id", id)
			.update();
	}

	@Override
	public List<TrabajoImpresion> enProceso() {
		return jdbc.sql("""
				SELECT %s FROM ticket_impresion
				WHERE estado = 'EN_PROCESO'
				ORDER BY id
				""".formatted(COLUMNAS))
			.query(MAPEADOR)
			.list();
	}

	@Override
	public Optional<TrabajoImpresion> porId(long id) {
		return jdbc.sql("""
				SELECT %s FROM ticket_impresion WHERE id = :id
				""".formatted(COLUMNAS))
			.param("id", id)
			.query(MAPEADOR)
			.optional();
	}

	@Override
	public List<TrabajoImpresion> todosDe(long ordenId) {
		return jdbc.sql("""
				SELECT %s FROM ticket_impresion
				WHERE orden_id = :ordenId
				ORDER BY id
				""".formatted(COLUMNAS))
			.param("ordenId", ordenId)
			.query(MAPEADOR)
			.list();
	}

	@Override
	public Optional<TrabajoImpresion> ultimoDe(long ordenId, TicketCopy copia) {
		return jdbc.sql("""
				SELECT %s FROM ticket_impresion
				WHERE orden_id = :ordenId AND copia = :copia
				ORDER BY id DESC
				LIMIT 1
				""".formatted(COLUMNAS))
			.param("ordenId", ordenId)
			.param("copia", copia.name())
			.query(MAPEADOR)
			.optional();
	}

	@Override
	public long reimpresionesHasta(long trabajoId) {
		return jdbc.sql("""
				SELECT COUNT(*) FROM ticket_impresion
				WHERE id <= :id AND reimpresion_de IS NOT NULL
				  AND orden_id = (SELECT orden_id FROM ticket_impresion WHERE id = :id)
				  AND copia = (SELECT copia FROM ticket_impresion WHERE id = :id)
				""")
			.param("id", trabajoId)
			.query(Long.class)
			.single();
	}

	@Override
	public Problemas problemasDeTicket() {
		// Conteo + primer folio en una sola consulta (sin materializar la
		// lista): último trabajo de alguna copia en FALLIDO, o la orden
		// cambió después de la última impresión (misma regla que el detalle).
		return jdbc.sql("""
				WITH problematicas AS (
				  SELECT o.folio, o.creado_at, o.id FROM orden o
				  WHERE EXISTS(
				          SELECT 1 FROM ticket_impresion t
				          WHERE t.orden_id = o.id AND t.estado = 'FALLIDO'
				            AND t.id = (SELECT MAX(t2.id) FROM ticket_impresion t2
				                        WHERE t2.orden_id = o.id AND t2.copia = t.copia))
				    OR (EXISTS(SELECT 1 FROM ticket_impresion t
				          WHERE t.orden_id = o.id AND t.estado = 'IMPRESO'
				            AND t.impreso_at IS NOT NULL)
				        AND o.actualizado_at > (
				          SELECT COALESCE(MAX(t.impreso_at), -1) FROM ticket_impresion t
				          WHERE t.orden_id = o.id))
				)
				SELECT (SELECT COUNT(*) FROM problematicas) AS total,
				       (SELECT folio FROM problematicas
				        ORDER BY creado_at DESC, id DESC LIMIT 1) AS primero
				""")
			.query((rs, fila) -> new Problemas(rs.getInt("total"), rs.getString("primero")))
			.single();
	}

	private static TrabajoImpresion mapear(ResultSet rs) throws SQLException {
		long reimpresionDe = rs.getLong("reimpresion_de");
		boolean sinReimpresion = rs.wasNull();
		return new TrabajoImpresion(rs.getLong("id"), rs.getLong("orden_id"),
				TicketCopy.valueOf(rs.getString("copia")),
				EstadoTrabajo.valueOf(rs.getString("estado")), rs.getInt("intentos"),
				instante(rs, "claimado_at"), instante(rs, "impreso_at"),
				rs.getLong("usuario_id"), sinReimpresion ? null : reimpresionDe,
				instante(rs, "creado_at"));
	}

	private static Instant instante(ResultSet rs, String columna) throws SQLException {
		long milis = rs.getLong(columna);
		return rs.wasNull() ? null : Instant.ofEpochMilli(milis);
	}

}
