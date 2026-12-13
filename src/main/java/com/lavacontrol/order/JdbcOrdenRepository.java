package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.Peso;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio JDBC de órdenes: SQL explícito con {@link JdbcClient}, sin ORM.
 *
 * <p>El folio sale del UPSERT de {@code secuencia_folio} (spec §8), que se
 * ejecuta en la misma transacción que la creación de la orden: si un ítem
 * falla, la secuencia se revierte con todo y ningún número queda consumido.
 * La lectura por folio trae los ítems en orden de línea.</p>
 */
@Repository
public class JdbcOrdenRepository implements OrdenRepository {

	private static final String COLUMNAS_ORDEN = """
			id, folio, cliente_id, estado, creado_at, actualizado_at,
			fecha_entrega_estimada, subtotal_centavos, ahorro_promocion_centavos,
			domicilio_centavos, iva_centavos, total_centavos, anticipo_centavos,
			saldo_centavos, creado_por, version, notas""";

	private static final String COLUMNAS_ITEM = """
			id, orden_id, linea, servicio_id, variante_id, descripcion, cantidad,
			peso_gramos, peso_facturable_gramos, cargas, precio_unitario_centavos,
			multiplicador, subtotal_centavos, iva_centavos, autorizado_por,
			observaciones""";

	private static final RowMapper<Orden> MAPEADOR_ORDEN = JdbcOrdenRepository::mapearOrden;

	private static final RowMapper<OrdenItem> MAPEADOR_ITEM = JdbcOrdenRepository::mapearItem;

	private final JdbcClient jdbc;

	public JdbcOrdenRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public int siguienteNumeroDeFolio(int anio) {
		return jdbc.sql("""
				INSERT INTO secuencia_folio (anio, ultimo_numero)
				VALUES (:anio, 1)
				ON CONFLICT(anio) DO UPDATE SET ultimo_numero = ultimo_numero + 1
				RETURNING ultimo_numero
				""")
			.param("anio", anio)
			.query(Integer.class)
			.single();
	}

	@Override
	public long insertar(Orden orden) {
		return jdbc.sql("""
				INSERT INTO orden
					(folio, cliente_id, estado, creado_at, actualizado_at,
					 fecha_entrega_estimada, subtotal_centavos, ahorro_promocion_centavos,
					 domicilio_centavos, iva_centavos, total_centavos, anticipo_centavos,
					 saldo_centavos, creado_por, version, notas)
				VALUES
					(:folio, :clienteId, :estado, :creadoAt, :actualizadoAt,
					 :fechaEstimada, :subtotal, :ahorro, :domicilio, :iva, :total,
					 :anticipo, :saldo, :creadoPor, :version, :notas)
				RETURNING id
				""")
			.param("folio", orden.folio())
			.param("clienteId", orden.clienteId())
			.param("estado", orden.estado().name())
			.param("creadoAt", orden.creadoAt().toEpochMilli())
			.param("actualizadoAt", orden.actualizadoAt().toEpochMilli())
			.param("fechaEstimada", texto(orden.fechaEntregaEstimada()))
			.param("subtotal", orden.subtotal().centavos())
			.param("ahorro", orden.ahorro().centavos())
			.param("domicilio", orden.domicilio().centavos())
			.param("iva", orden.iva().centavos())
			.param("total", orden.total().centavos())
			.param("anticipo", orden.anticipo().centavos())
			.param("saldo", orden.saldo().centavos())
			.param("creadoPor", orden.creadoPor())
			.param("version", orden.version())
			.param("notas", orden.notas())
			.query(Long.class)
			.single();
	}

	@Override
	public void insertarItem(OrdenItem item) {
		jdbc.sql("""
				INSERT INTO orden_item
					(orden_id, linea, servicio_id, variante_id, descripcion, cantidad,
					 peso_gramos, peso_facturable_gramos, cargas, precio_unitario_centavos,
					 multiplicador, subtotal_centavos, iva_centavos, promocion_aplicada,
					 ahorro_centavos, autorizado_por, observaciones)
				VALUES
					(:ordenId, :linea, :servicioId, :varianteId, :descripcion, :cantidad,
					 :peso, :pesoFacturable, :cargas, :precioUnitario, :multiplicador,
					 :subtotal, :iva, 0, 0, :autorizadoPor, :observaciones)
				""")
			.param("ordenId", item.ordenId())
			.param("linea", item.linea())
			.param("servicioId", item.servicioId())
			.param("varianteId", item.varianteId())
			.param("descripcion", item.descripcion())
			.param("cantidad", item.cantidad())
			.param("peso", item.peso().gramos())
			.param("pesoFacturable", item.pesoFacturable().gramos())
			.param("cargas", item.cargas())
			.param("precioUnitario", item.precioUnitario().centavos())
			.param("multiplicador", item.multiplicador())
			.param("subtotal", item.subtotal().centavos())
			.param("iva", item.iva().centavos())
			.param("autorizadoPor", item.autorizadoPor())
			.param("observaciones", item.observaciones())
			.update();
	}

	@Override
	public Optional<Orden> porFolio(String folio) {
		return jdbc.sql("""
				SELECT %s FROM orden WHERE folio = :folio
				""".formatted(COLUMNAS_ORDEN))
			.param("folio", folio)
			.query(MAPEADOR_ORDEN)
			.optional()
			.map(orden -> orden.conItems(itemsDe(orden.id())));
	}

	@Override
	public int actualizarEstado(long ordenId, EstadoOrden estado, long actualizadoAt,
			int versionEsperada) {
		return jdbc.sql("""
				UPDATE orden
				SET estado = :estado, actualizado_at = :ahora, version = version + 1
				WHERE id = :id AND version = :version
				""")
			.param("id", ordenId)
			.param("estado", estado.name())
			.param("ahora", actualizadoAt)
			.param("version", versionEsperada)
			.update();
	}

	@Override
	public boolean lineasPendientesDeAutorizacion(long ordenId) {
		Integer existe = jdbc.sql("""
				SELECT EXISTS(SELECT 1 FROM orden_item
					WHERE orden_id = :ordenId AND autorizado_por IS NULL)
				""")
			.param("ordenId", ordenId)
			.query(Integer.class)
			.single();
		return existe == 1;
	}

	private List<OrdenItem> itemsDe(long ordenId) {
		return jdbc.sql("""
				SELECT %s FROM orden_item WHERE orden_id = :ordenId ORDER BY linea
				""".formatted(COLUMNAS_ITEM))
			.param("ordenId", ordenId)
			.query(MAPEADOR_ITEM)
			.list();
	}

	private static Orden mapearOrden(ResultSet rs, int fila) throws SQLException {
		return new Orden(
				rs.getLong("id"),
				rs.getString("folio"),
				rs.getLong("cliente_id"),
				EstadoOrden.valueOf(rs.getString("estado")),
				Instant.ofEpochMilli(rs.getLong("creado_at")),
				Instant.ofEpochMilli(rs.getLong("actualizado_at")),
				fechaEstimada(rs),
				new Dinero(rs.getLong("subtotal_centavos")),
				new Dinero(rs.getLong("ahorro_promocion_centavos")),
				new Dinero(rs.getLong("domicilio_centavos")),
				new Dinero(rs.getLong("iva_centavos")),
				new Dinero(rs.getLong("total_centavos")),
				new Dinero(rs.getLong("anticipo_centavos")),
				new Dinero(rs.getLong("saldo_centavos")),
				rs.getLong("creado_por"),
				rs.getInt("version"),
				rs.getString("notas"),
				List.of());
	}

	private static OrdenItem mapearItem(ResultSet rs, int fila) throws SQLException {
		return new OrdenItem(
				rs.getLong("id"),
				rs.getLong("orden_id"),
				rs.getInt("linea"),
				rs.getLong("servicio_id"),
				variante(rs),
				rs.getString("descripcion"),
				rs.getInt("cantidad"),
				new Peso(rs.getLong("peso_gramos")),
				new Peso(rs.getLong("peso_facturable_gramos")),
				rs.getInt("cargas"),
				new Dinero(rs.getLong("precio_unitario_centavos")),
				rs.getInt("multiplicador"),
				new Dinero(rs.getLong("subtotal_centavos")),
				new Dinero(rs.getLong("iva_centavos")),
				autorizado(rs),
				rs.getString("observaciones"));
	}

	/** {@code fecha_entrega_estimada} es TEXT ISO; nula si no se capturó. */
	private static LocalDate fechaEstimada(ResultSet rs) throws SQLException {
		String valor = rs.getString("fecha_entrega_estimada");
		return valor == null ? null : LocalDate.parse(valor);
	}

	/** La variante es nullable: solo existe en los tipos con variante. */
	private static Long variante(ResultSet rs) throws SQLException {
		long id = rs.getLong("variante_id");
		return rs.wasNull() ? null : id;
	}

	/** Nulo mientras la línea esté pendiente de autorización (spec §10). */
	private static Long autorizado(ResultSet rs) throws SQLException {
		long id = rs.getLong("autorizado_por");
		return rs.wasNull() ? null : id;
	}

	private static String texto(LocalDate fecha) {
		return fecha == null ? null : fecha.toString();
	}

}
