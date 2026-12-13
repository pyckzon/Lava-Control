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

	private static final String COLUMNAS_ITEM = """
			id, orden_id, linea, servicio_id, variante_id, descripcion, cantidad,
			peso_gramos, peso_facturable_gramos, cargas, precio_unitario_centavos,
			multiplicador, subtotal_centavos, iva_centavos, autorizado_por,
			observaciones""";

	/** Columnas de {@code orden}, en el orden del mapeo. */
	private static final List<String> COLUMNAS_ORDEN = List.of(
			"id", "folio", "cliente_id", "estado", "creado_at", "actualizado_at",
			"fecha_entrega_estimada", "subtotal_centavos", "ahorro_promocion_centavos",
			"domicilio_centavos", "iva_centavos", "total_centavos", "anticipo_centavos",
			"saldo_centavos", "creado_por", "version", "notas");

	private static final RowMapper<Orden> MAPEADOR_ORDEN = JdbcOrdenRepository::mapearOrden;

	private static final RowMapper<OrdenItem> MAPEADOR_ITEM = JdbcOrdenRepository::mapearItem;

	/** Las columnas de {@code orden} con el prefijo indicado (`` o nada). */
	private static String columnasOrden(String prefijo) {
		StringBuilder texto = new StringBuilder();
		for (String columna : COLUMNAS_ORDEN) {
			if (texto.length() > 0) {
				texto.append(", ");
			}
			texto.append(prefijo).append(columna);
		}
		return texto.toString();
	}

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
				""".formatted(columnasOrden("")))
			.param("folio", folio)
			.query(MAPEADOR_ORDEN)
			.optional()
			.map(orden -> orden.conItems(itemsDe(orden.id())));
	}

	@Override
	public Optional<String> folioDe(long ordenId) {
		return jdbc.sql("SELECT folio FROM orden WHERE id = :ordenId")
			.param("ordenId", ordenId)
			.query(String.class)
			.optional();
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

	@Override
	public List<OrdenEnLista> buscar(String folio, String nombreNormalizado,
			String digitosTelefono, EstadoOrden estado, Long creadoDesde, Long creadoHasta,
			int limite) {
		// Una sola consulta trae la orden, el cliente y el aviso de costura
		// pendiente: sin una lectura por fila. El texto de cliente se compara
		// contra las columnas normalizadas con instr() (literal), como la
		// búsqueda de clientes (ADR-048): un % o _ tecleado no actúa como
		// comodín.
		return jdbc.sql("""
				SELECT %s, c.nombre AS cliente_nombre, c.telefono AS cliente_telefono,
				       EXISTS(SELECT 1 FROM orden_item i
				              WHERE i.orden_id = o.id AND i.autorizado_por IS NULL)
				       AS costura_pendiente
				FROM orden o
				JOIN cliente c ON c.id = o.cliente_id
				WHERE (:folio = '' OR o.folio = :folio)
				  AND (:estado = '' OR o.estado = :estado)
				  AND (:desde IS NULL OR o.creado_at >= :desde)
				  AND (:hasta IS NULL OR o.creado_at < :hasta)
				  AND (
				       (:nombre = '' AND :digitos = '')
				    OR (:nombre <> '' AND instr(c.nombre_normalizado, :nombre) > 0)
				    OR (:digitos <> '' AND instr(c.telefono_normalizado, :digitos) > 0)
				  )
				ORDER BY o.creado_at DESC, o.id DESC
				LIMIT :limite
				""".formatted(columnasOrden("o.")))
			.param("folio", folio)
			.param("estado", estado == null ? "" : estado.name())
			.param("desde", creadoDesde)
			.param("hasta", creadoHasta)
			.param("nombre", nombreNormalizado)
			.param("digitos", digitosTelefono)
			.param("limite", limite)
			.query((rs, fila) -> new OrdenEnLista(mapearOrden(rs, fila),
					rs.getString("cliente_nombre"), rs.getString("cliente_telefono"),
					rs.getInt("costura_pendiente") == 1))
			.list();
	}

	@Override
	public List<LineaPendiente> pendientesDeAutorizacion(int limite) {
		// Solo órdenes en RECIBIDA: fuera de ese estado la cola no opera
		// (spec §10) y una orden cancelada no debe exhibir costuras por
		// autorizar. Más antiguas primero y con tope, sin paginación.
		return jdbc.sql("""
				SELECT o.folio, i.linea, c.nombre AS cliente_nombre,
				       c.telefono AS cliente_telefono, i.descripcion,
				       i.precio_unitario_centavos AS monto, o.creado_at
				FROM orden_item i
				JOIN orden o ON o.id = i.orden_id
				JOIN cliente c ON c.id = o.cliente_id
				JOIN servicio s ON s.id = i.servicio_id
				WHERE i.autorizado_por IS NULL AND s.requiere_autorizacion = 1
				  AND o.estado = 'RECIBIDA'
				ORDER BY o.creado_at ASC, o.id ASC, i.linea ASC
				LIMIT :limite
				""")
			.param("limite", limite)
			.query((rs, fila) -> new LineaPendiente(rs.getString("folio"), rs.getInt("linea"),
					rs.getString("cliente_nombre"), rs.getString("cliente_telefono"),
					rs.getString("descripcion"), new Dinero(rs.getLong("monto")),
					Instant.ofEpochMilli(rs.getLong("creado_at"))))
			.list();
	}

	@Override
	public void borrarItems(long ordenId) {
		jdbc.sql("DELETE FROM orden_item WHERE orden_id = :ordenId")
			.param("ordenId", ordenId)
			.update();
	}

	@Override
	public int autorizarLinea(long itemId, long usuarioId) {
		return jdbc.sql("""
				UPDATE orden_item SET autorizado_por = :usuario
				WHERE id = :id AND autorizado_por IS NULL
				""")
			.param("id", itemId)
			.param("usuario", usuarioId)
			.update();
	}

	@Override
	public int actualizarTotales(long ordenId, Dinero subtotal, Dinero iva, Dinero total,
			Dinero saldo, long actualizadoAt, int versionEsperada) {
		return jdbc.sql("""
				UPDATE orden
				SET subtotal_centavos = :subtotal, iva_centavos = :iva,
				    total_centavos = :total, saldo_centavos = :saldo,
				    actualizado_at = :ahora, version = version + 1
				WHERE id = :id AND version = :version
				""")
			.param("id", ordenId)
			.param("subtotal", subtotal.centavos())
			.param("iva", iva.centavos())
			.param("total", total.centavos())
			.param("saldo", saldo.centavos())
			.param("ahora", actualizadoAt)
			.param("version", versionEsperada)
			.update();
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
