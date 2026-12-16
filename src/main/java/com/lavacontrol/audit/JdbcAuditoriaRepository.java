package com.lavacontrol.audit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio JDBC de {@code evento_auditoria}. Solo inserta y consulta: la
 * tabla no admite UPDATE ni DELETE (triggers de la migración V1).
 */
@Repository
public class JdbcAuditoriaRepository implements AuditoriaRepository {

	private static final String COLUMNAS = """
			e.id, e.entidad, e.entidad_id, e.accion, e.actor_id, e.ocurrido_at,
			e.antes, e.despues, e.hash_anterior, e.hash_actual""";

	private static final String FILTROS = """
			WHERE (:entidad IS NULL OR e.entidad = :entidad)
			  AND (:accion IS NULL OR e.accion = :accion)
			  AND (:actor IS NULL OR u.username = :actor)
			  AND (:desde IS NULL OR e.ocurrido_at >= :desde)
			  AND (:hasta IS NULL OR e.ocurrido_at <= :hasta)""";

	private static final RowMapper<EventoAuditoria> MAPEADOR_EVENTO =
			JdbcAuditoriaRepository::mapearEvento;

	private static final RowMapper<AuditoriaFila> MAPEADOR_FILA =
			(rs, fila) -> new AuditoriaFila(mapearEvento(rs, fila), rs.getString("actor_nombre"));

	private final JdbcClient jdbc;

	public JdbcAuditoriaRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public Optional<String> hashUltimo() {
		return jdbc.sql("""
				SELECT hash_actual FROM evento_auditoria
				ORDER BY id DESC LIMIT 1
				""")
			.query(String.class)
			.optional();
	}

	@Override
	public EventoAuditoria insertar(NuevoEventoAuditoria nuevo) {
		return jdbc.sql("""
				INSERT INTO evento_auditoria
					(entidad, entidad_id, accion, actor_id, ocurrido_at,
					 antes, despues, hash_anterior, hash_actual)
				VALUES (:entidad, :entidadId, :accion, :actorId, :ocurridoAt,
					 :antes, :despues, :hashAnterior, :hashActual)
				RETURNING id, entidad, entidad_id, accion, actor_id, ocurrido_at,
					  antes, despues, hash_anterior, hash_actual
				""")
			.param("entidad", nuevo.entidad())
			.param("entidadId", nuevo.entidadId())
			.param("accion", nuevo.accion())
			.param("actorId", nuevo.actorId())
			.param("ocurridoAt", nuevo.ocurridoAt().toEpochMilli())
			.param("antes", nuevo.antes())
			.param("despues", nuevo.despues())
			.param("hashAnterior", nuevo.hashAnterior())
			.param("hashActual", nuevo.hashActual())
			.query(MAPEADOR_EVENTO)
			.optional()
			.orElseThrow(() -> new IllegalStateException(
					"no se pudo insertar el evento de auditoría"));
	}

	@Override
	public List<EventoAuditoria> todasPorOrdenDeId() {
		return jdbc.sql("""
				SELECT %s
				FROM evento_auditoria e
				ORDER BY e.id ASC
				""".formatted(COLUMNAS))
			.query(MAPEADOR_EVENTO)
			.list();
	}

	@Override
	public List<AuditoriaFila> buscar(String entidad, String accion, String actor,
			Instant desde, Instant hasta, int limite, int offset) {
		return jdbc.sql("""
				SELECT %s, u.nombre AS actor_nombre
				FROM evento_auditoria e
				LEFT JOIN usuario u ON u.id = e.actor_id
				%s
				ORDER BY e.id DESC
				LIMIT :limite OFFSET :offset
				""".formatted(COLUMNAS, FILTROS))
			.param("entidad", entidad)
			.param("accion", accion)
			.param("actor", actor)
			.param("desde", epoch(desde))
			.param("hasta", epoch(hasta))
			.param("limite", limite)
			.param("offset", offset)
			.query(MAPEADOR_FILA)
			.list();
	}

	@Override
	public List<AuditoriaFila> porEntidadYId(String entidad, String entidadId, int limite) {
		return jdbc.sql("""
				SELECT %s, u.nombre AS actor_nombre
				FROM evento_auditoria e
				LEFT JOIN usuario u ON u.id = e.actor_id
				WHERE e.entidad = :entidad AND e.entidad_id = :entidadId
				ORDER BY e.id DESC
				LIMIT :limite
				""".formatted(COLUMNAS))
			.param("entidad", entidad)
			.param("entidadId", entidadId)
			.param("limite", limite)
			.query(MAPEADOR_FILA)
			.list();
	}

	@Override
	public long contar(String entidad, String accion, String actor,
			Instant desde, Instant hasta) {
		Long total = jdbc.sql("""
				SELECT COUNT(*)
				FROM evento_auditoria e
				LEFT JOIN usuario u ON u.id = e.actor_id
				%s
				""".formatted(FILTROS))
			.param("entidad", entidad)
			.param("accion", accion)
			.param("actor", actor)
			.param("desde", epoch(desde))
			.param("hasta", epoch(hasta))
			.query(Long.class)
			.single();
		return total;
	}

	private static Long epoch(Instant instante) {
		return instante == null ? null : instante.toEpochMilli();
	}

	private static EventoAuditoria mapearEvento(ResultSet rs, int fila) throws SQLException {
		return new EventoAuditoria(
				rs.getLong("id"),
				rs.getString("entidad"),
				rs.getString("entidad_id"),
				rs.getString("accion"),
				actorNulo(rs),
				Instant.ofEpochMilli(rs.getLong("ocurrido_at")),
				rs.getString("antes"),
				rs.getString("despues"),
				rs.getString("hash_anterior"),
				rs.getString("hash_actual"));
	}

	private static Long actorNulo(ResultSet rs) throws SQLException {
		long actorId = rs.getLong("actor_id");
		return rs.wasNull() ? null : actorId;
	}

}
