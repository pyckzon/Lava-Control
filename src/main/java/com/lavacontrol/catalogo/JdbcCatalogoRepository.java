package com.lavacontrol.catalogo;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Repositorio JDBC del catálogo: SQL explícito con {@link JdbcClient}, sin ORM.
 * Las lecturas traen servicios, variantes y tramos en consultas separadas y los
 * agrupan en memoria: el catálogo es pequeño y así se evita un recorrido por
 * servicio. Los tramos viajan con el servicio, también los que están de baja:
 * la pantalla los muestra para poder reactivarlos y la regla de venta filtra
 * por {@code activo} (ADR-049).
 */
@Repository
public class JdbcCatalogoRepository implements CatalogoRepository {

	private static final String COLUMNAS_SERVICIO = """
			id, codigo, nombre, tipo_calculo, minimo_gramos, minimo_centavos,
			requiere_autorizacion, permite_promocion, activo, orden""";

	private static final String COLUMNAS_VARIANTE = """
			id, servicio_id, nombre, precio_centavos, precio_comision_centavos,
			es_grande, es_extra_grande, activo, unidades_tramo""";

	private static final RowMapper<Servicio> MAPEADOR_SERVICIO = (rs, fila) -> new Servicio(
			rs.getLong("id"),
			rs.getString("codigo"),
			rs.getString("nombre"),
			TipoCalculo.valueOf(rs.getString("tipo_calculo")),
			rs.getLong("minimo_gramos"),
			rs.getLong("minimo_centavos"),
			rs.getInt("requiere_autorizacion") == 1,
			rs.getInt("permite_promocion") == 1,
			rs.getInt("activo") == 1,
			rs.getInt("orden"),
			List.of());

	private static final RowMapper<VarianteServicio> MAPEADOR_VARIANTE = (rs, fila) -> new VarianteServicio(
			rs.getLong("id"),
			rs.getLong("servicio_id"),
			rs.getString("nombre"),
			rs.getLong("precio_centavos"),
			comisionONula(rs),
			rs.getInt("es_grande") == 1,
			rs.getInt("es_extra_grande") == 1,
			rs.getInt("activo") == 1,
			rs.getInt("unidades_tramo"));

	/** La comisión es nullable: {@code null} significa "sin comisión". */
	private static Long comisionONula(ResultSet rs) throws SQLException {
		long comision = rs.getLong("precio_comision_centavos");
		return rs.wasNull() ? null : comision;
	}

	private final JdbcClient jdbc;
	private final TramoRepository tramos;

	public JdbcCatalogoRepository(JdbcClient jdbc, TramoRepository tramos) {
		this.jdbc = jdbc;
		this.tramos = tramos;
	}

	@Override
	public List<Servicio> todos() {
		List<VarianteServicio> variantes = jdbc.sql("""
				SELECT %s FROM servicio_variante ORDER BY id
				""".formatted(COLUMNAS_VARIANTE))
			.query(MAPEADOR_VARIANTE)
			.list();

		Map<Long, List<VarianteServicio>> porServicio = new LinkedHashMap<>();
		for (VarianteServicio variante : variantes) {
			porServicio.computeIfAbsent(variante.servicioId(), clave -> new ArrayList<>())
				.add(variante);
		}

		Map<Long, List<Tramo>> tramosPorServicio = agruparTramos(tramos.listarTodos());

		List<Servicio> servicios = jdbc.sql("""
				SELECT %s FROM servicio ORDER BY orden, id
				""".formatted(COLUMNAS_SERVICIO))
			.query(MAPEADOR_SERVICIO)
			.list();

		List<Servicio> completos = new ArrayList<>(servicios.size());
		for (Servicio servicio : servicios) {
			completos.add(new Servicio(servicio.id(), servicio.codigo(), servicio.nombre(),
					servicio.tipo(), servicio.minimoGramos(), servicio.minimoCentavos(),
					servicio.requiereAutorizacion(), servicio.permitePromocion(),
					servicio.activo(), servicio.orden(),
					porServicio.getOrDefault(servicio.id(), List.of()),
					tramosPorServicio.getOrDefault(servicio.id(), List.of())));
		}
		return List.copyOf(completos);
	}

	/**
	 * El servicio con sus variantes y su <strong>tabla completa</strong> de
	 * tramos (también los inactivos): quien edita debe ver todo lo que hay.
	 */
	@Override
	public Optional<Servicio> porId(long id) {
		return jdbc.sql("""
				SELECT %s FROM servicio WHERE id = :id
				""".formatted(COLUMNAS_SERVICIO))
			.param("id", id)
			.query(MAPEADOR_SERVICIO)
			.optional()
			.map(servicio -> new Servicio(servicio.id(), servicio.codigo(), servicio.nombre(),
					servicio.tipo(), servicio.minimoGramos(), servicio.minimoCentavos(),
					servicio.requiereAutorizacion(), servicio.permitePromocion(),
					servicio.activo(), servicio.orden(), variantesDe(servicio.id()),
					tramos.listarPorServicio(servicio.id())));
	}

	@Override
	public Optional<VarianteServicio> variantePorId(long id) {
		return jdbc.sql("""
				SELECT %s FROM servicio_variante WHERE id = :id
				""".formatted(COLUMNAS_VARIANTE))
			.param("id", id)
			.query(MAPEADOR_VARIANTE)
			.optional();
	}

	@Override
	public boolean existeCodigo(String codigo) {
		Long total = jdbc.sql("SELECT COUNT(*) FROM servicio WHERE codigo = :codigo")
			.param("codigo", codigo)
			.query(Long.class)
			.single();
		return total > 0;
	}

	@Override
	public int siguienteOrden() {
		Long maximo = jdbc.sql("SELECT MAX(orden) FROM servicio").query(Long.class).single();
		return maximo == null ? 1 : maximo.intValue() + 1;
	}

	@Override
	public long insertarServicio(String codigo, String nombre, TipoCalculo tipo,
			long minimoGramos, long minimoCentavos, boolean requiereAutorizacion, boolean activo,
			int orden) {
		try {
			return jdbc.sql("""
					INSERT INTO servicio
						(codigo, nombre, tipo_calculo, minimo_gramos, minimo_centavos,
						 requiere_autorizacion, permite_promocion, activo, orden)
					VALUES (:codigo, :nombre, :tipo, :gramos, :centavos, :autoriza, 0, :activo, :orden)
					RETURNING id
					""")
				.param("codigo", codigo)
				.param("nombre", nombre)
				.param("tipo", tipo.name())
				.param("gramos", minimoGramos)
				.param("centavos", minimoCentavos)
				.param("autoriza", requiereAutorizacion ? 1 : 0)
				.param("activo", activo ? 1 : 0)
				.param("orden", orden)
				.query(Long.class)
				.single();
		}
		catch (UncategorizedSQLException e) {
			if (esCodigoDuplicado(e)) {
				throw new DuplicateKeyException("servicio.codigo duplicado", e);
			}
			throw e;
		}
	}

	@Override
	public void actualizarServicio(long id, String nombre, long minimoGramos,
			long minimoCentavos) {
		jdbc.sql("""
				UPDATE servicio
				SET nombre = :nombre, minimo_gramos = :gramos, minimo_centavos = :centavos
				WHERE id = :id
				""")
			.param("id", id)
			.param("nombre", nombre)
			.param("gramos", minimoGramos)
			.param("centavos", minimoCentavos)
			.update();
	}

	@Override
	public void actualizarActivoServicio(long id, boolean activo) {
		jdbc.sql("UPDATE servicio SET activo = :activo WHERE id = :id")
			.param("id", id)
			.param("activo", activo ? 1 : 0)
			.update();
	}

	@Override
	public long insertarVariante(long servicioId, String nombre, long precioCentavos,
			Long precioComisionCentavos, boolean esGrande, boolean esExtraGrande, boolean activo) {
		try {
			return jdbc.sql("""
					INSERT INTO servicio_variante
						(servicio_id, nombre, precio_centavos, precio_comision_centavos,
						 es_grande, es_extra_grande, activo)
					VALUES (:servicio, :nombre, :precio, :comision, :grande, :extra, :activo)
					RETURNING id
					""")
				.param("servicio", servicioId)
				.param("nombre", nombre)
				.param("precio", precioCentavos)
				.param("comision", precioComisionCentavos)
				.param("grande", esGrande ? 1 : 0)
				.param("extra", esExtraGrande ? 1 : 0)
				.param("activo", activo ? 1 : 0)
				.query(Long.class)
				.single();
		}
		catch (UncategorizedSQLException e) {
			if (esVarianteDuplicada(e)) {
				throw new DuplicateKeyException("servicio_variante duplicada", e);
			}
			throw e;
		}
	}

	@Override
	public void actualizarVariante(long id, String nombre, long precioCentavos,
			Long precioComisionCentavos) {
		jdbc.sql("""
				UPDATE servicio_variante
				SET nombre = :nombre, precio_centavos = :precio,
					precio_comision_centavos = :comision
				WHERE id = :id
				""")
			.param("id", id)
			.param("nombre", nombre)
			.param("precio", precioCentavos)
			.param("comision", precioComisionCentavos)
			.update();
	}

	@Override
	public void actualizarActivoVariante(long id, boolean activo) {
		jdbc.sql("UPDATE servicio_variante SET activo = :activo WHERE id = :id")
			.param("id", id)
			.param("activo", activo ? 1 : 0)
			.update();
	}

	@Override
	public Optional<Promocion> promocionActiva(long servicioId, int diaSemana,
			LocalDate fecha) {
		return jdbc.sql("""
				SELECT id, nombre, dia_semana, servicio_id,
				       precio_promocional_kg_centavos, requiere_pago_anticipado,
				       vigente_desde, vigente_hasta, activo
				FROM promocion
				WHERE servicio_id = :servicioId AND dia_semana = :dia AND activo = 1
				  AND vigente_desde <= :fecha
				  AND (vigente_hasta IS NULL OR vigente_hasta >= :fecha)
				ORDER BY id DESC
				LIMIT 1
				""")
			.param("servicioId", servicioId)
			.param("dia", diaSemana)
			.param("fecha", fecha.toString())
			.query((rs, fila) -> new Promocion(rs.getLong("id"), rs.getString("nombre"),
					rs.getInt("dia_semana"), rs.getLong("servicio_id"),
					rs.getLong("precio_promocional_kg_centavos"),
					rs.getInt("requiere_pago_anticipado") == 1,
					LocalDate.parse(rs.getString("vigente_desde")),
					rs.getString("vigente_hasta") == null ? null
							: LocalDate.parse(rs.getString("vigente_hasta")),
					rs.getInt("activo") == 1))
			.optional();
	}

	@Override
	public Optional<Promocion> promocionPorId(long id) {
		return jdbc.sql("""
				SELECT id, nombre, dia_semana, servicio_id,
				       precio_promocional_kg_centavos, requiere_pago_anticipado,
				       vigente_desde, vigente_hasta, activo
				FROM promocion WHERE id = :id
				""")
			.param("id", id)
			.query((rs, fila) -> new Promocion(rs.getLong("id"), rs.getString("nombre"),
					rs.getInt("dia_semana"), rs.getLong("servicio_id"),
					rs.getLong("precio_promocional_kg_centavos"),
					rs.getInt("requiere_pago_anticipado") == 1,
					LocalDate.parse(rs.getString("vigente_desde")),
					rs.getString("vigente_hasta") == null ? null
							: LocalDate.parse(rs.getString("vigente_hasta")),
					rs.getInt("activo") == 1))
			.optional();
	}

	private List<VarianteServicio> variantesDe(long servicioId) {
		return jdbc.sql("""
				SELECT %s FROM servicio_variante WHERE servicio_id = :servicio ORDER BY id
				""".formatted(COLUMNAS_VARIANTE))
			.param("servicio", servicioId)
			.query(MAPEADOR_VARIANTE)
			.list();
	}

	/** Los tramos agrupados por servicio, en el orden de la tabla. */
	private static Map<Long, List<Tramo>> agruparTramos(List<Tramo> tramos) {
		Map<Long, List<Tramo>> porServicio = new LinkedHashMap<>();
		for (Tramo tramo : tramos) {
			porServicio.computeIfAbsent(tramo.servicioId(), clave -> new ArrayList<>())
				.add(tramo);
		}
		return porServicio;
	}

	/**
	 * SQLite devuelve el código 19 sin traducir; el servicio necesita
	 * {@link DuplicateKeyException} para responder 409.
	 */
	private static boolean esCodigoDuplicado(UncategorizedSQLException e) {
		return mensajeDe(e).contains("UNIQUE constraint failed: servicio.codigo");
	}

	private static boolean esVarianteDuplicada(UncategorizedSQLException e) {
		return mensajeDe(e).contains("UNIQUE constraint failed: servicio_variante");
	}

	private static String mensajeDe(UncategorizedSQLException e) {
		SQLException causa = e.getSQLException();
		return causa != null && causa.getMessage() != null ? causa.getMessage() : "";
	}

}
