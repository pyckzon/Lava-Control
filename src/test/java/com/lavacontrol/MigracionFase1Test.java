package com.lavacontrol;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integración de las migraciones de la Fase 1 contra SQLite en archivo
 * temporal. No levanta el contexto de Spring.
 *
 * <p><strong>Excepción única a "no editar una migración aplicada":</strong>
 * {@code V1} y {@code V2} fueron editadas para sustituir nombres reales de
 * empleadas por datos sintéticos y para no publicar datos del negocio en un
 * repositorio público (ADR-045). Ninguna instalación real había aplicado
 * esas migraciones: la primera publicación es el mismo push que las contiene.
 * A partir de ahí la regla vuelve a regir sin excepciones: una migración ya
 * aplicada solo se cambia añadiendo una {@code Vn} nueva, forward-only.</p>
 */
class MigracionFase1Test {

	private static final List<String> TABLAS_FASE1 = List.of(
			"usuario", "empleado", "cliente", "servicio", "servicio_variante",
			"servicio_tramo", "promocion", "secuencia_folio", "orden", "orden_item",
			"ticket_impresion", "evento_auditoria", "negocio", "pago");

	@TempDir
	Path temp;

	private String url;

	@BeforeEach
	void aplicarMigraciones() {
		Path archivo = temp.resolve("fase1.db");
		url = "jdbc:sqlite:" + archivo;
		Flyway.configure()
			.dataSource(url, null, null)
			.locations("classpath:db/migration")
			.load()
			.migrate();
	}

	private Connection conexion() throws SQLException {
		Connection connection = DriverManager.getConnection(url);
		try (Statement statement = connection.createStatement()) {
			statement.execute("PRAGMA foreign_keys = ON");
		}
		return connection;
	}

	private int contar(String sql) throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			assertThat(rs.next()).isTrue();
			return rs.getInt(1);
		}
	}

	private int consultarInt(String sql) throws SQLException {
		return contar(sql);
	}

	private String consultarString(String sql) throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			assertThat(rs.next()).isTrue();
			return rs.getString(1);
		}
	}

	private List<String> consultarLista(String sql) throws SQLException {
		List<String> valores = new ArrayList<>();
		try (Connection c = conexion(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			while (rs.next()) {
				valores.add(rs.getString(1));
			}
		}
		return valores;
	}

	private void ejecutar(String sql) throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement()) {
			s.execute(sql);
		}
	}

	private long insertarUsuario(String username) throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement()) {
			s.executeUpdate("""
					INSERT INTO usuario (username, password_hash, nombre, rol, creado_at, actualizado_at)
					VALUES ('%s', 'hash', 'Operadora', 'OPERADOR', 1, 1)
					""".formatted(username));
			try (ResultSet rs = s.executeQuery("SELECT last_insert_rowid()")) {
				assertThat(rs.next()).isTrue();
				return rs.getLong(1);
			}
		}
	}

	private long insertarCliente() throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement()) {
			s.executeUpdate("""
					INSERT INTO cliente (nombre, creado_at, actualizado_at)
					VALUES ('Cliente Prueba', 1, 1)
					""");
			try (ResultSet rs = s.executeQuery("SELECT last_insert_rowid()")) {
				assertThat(rs.next()).isTrue();
				return rs.getLong(1);
			}
		}
	}

	private long insertarOrden(long clienteId, long usuarioId, String folio) throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement()) {
			s.executeUpdate("""
					INSERT INTO orden (folio, cliente_id, estado, creado_at, actualizado_at, creado_por)
					VALUES ('%s', %d, 'RECIBIDA', 1, 1, %d)
					""".formatted(folio, clienteId, usuarioId));
			try (ResultSet rs = s.executeQuery("SELECT last_insert_rowid()")) {
				assertThat(rs.next()).isTrue();
				return rs.getLong(1);
			}
		}
	}

	private void insertarTicket(long ordenId, String copia, String estado, Long reimpresionDe)
			throws SQLException {
		String columnaReimpresion = reimpresionDe == null ? "NULL" : String.valueOf(reimpresionDe);
		ejecutar("""
				INSERT INTO ticket_impresion (orden_id, copia, estado, reimpresion_de, usuario_id, creado_at)
				VALUES (%d, '%s', '%s', %s, 1, 1)
				""".formatted(ordenId, copia, estado, columnaReimpresion));
	}

	private void insertarEvento() throws SQLException {
		ejecutar("""
				INSERT INTO evento_auditoria
					(entidad, entidad_id, accion, ocurrido_at, hash_anterior, hash_actual)
				VALUES ('CLIENTE', '1', 'CLIENTE_CREADO', 1, 'x', 'y')
				""");
	}

	// ---------------------------------------------------------- migración

	@Test
	void migracion_aplicaLasOnceVersionesSinErrores() throws SQLException {
		List<String> versiones = new ArrayList<>();
		try (Connection c = conexion(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery(
						"SELECT version, success FROM flyway_schema_history ORDER BY installed_rank")) {
			while (rs.next()) {
				assertThat(rs.getInt("success")).as("migración exitosa").isOne();
				versiones.add(rs.getString("version"));
			}
		}

		assertThat(versiones).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11");
	}

	@Test
	void v11_backfillDeEstadosPorServicioYCompletadoAt() throws Exception {
		// BD escalonada: se migra hasta V10, se siembran órdenes en cada
		// estado con un ítem, y al migrar a V11 el backfill mapea cada una.
		Path archivo = temp.resolve("v11.db");
		String url11 = "jdbc:sqlite:" + archivo;
		Flyway.configure().dataSource(url11, null, null)
			.locations("classpath:db/migration").target("10").load().migrate();
		long ordenRecibida;
		long ordenProceso;
		long ordenLista;
		long ordenEntregada;
		long ordenCancelada;
		try (Connection c = DriverManager.getConnection(url11);
				Statement s = c.createStatement()) {
			s.execute("PRAGMA foreign_keys = ON");
			s.executeUpdate("""
					INSERT INTO usuario (username, password_hash, nombre, rol, creado_at, actualizado_at)
					VALUES ('operadora', 'hash', 'Operadora', 'OPERADOR', 1, 1)
					""");
			s.executeUpdate("""
					INSERT INTO cliente (nombre, creado_at, actualizado_at)
					VALUES ('Cliente Prueba', 1, 1)
					""");
			ordenRecibida = insertarOrdenEstado(s, 1, 1, "LAV-2026-000011", "RECIBIDA", 555);
			ordenProceso = insertarOrdenEstado(s, 1, 1, "LAV-2026-000012", "EN_PROCESO", 555);
			ordenLista = insertarOrdenEstado(s, 1, 1, "LAV-2026-000013", "LISTA", 777);
			ordenEntregada = insertarOrdenEstado(s, 1, 1, "LAV-2026-000014", "ENTREGADA", 888);
			ordenCancelada = insertarOrdenEstado(s, 1, 1, "LAV-2026-000015", "CANCELADA", 999);
			for (long ordenId : List.of(ordenRecibida, ordenProceso, ordenLista,
					ordenEntregada, ordenCancelada)) {
				s.executeUpdate("""
						INSERT INTO orden_item (orden_id, linea, servicio_id, descripcion,
						    cantidad, precio_unitario_centavos, subtotal_centavos)
						SELECT %d, 1, id, 'Lavado', 1, 2000, 12400 FROM servicio
						WHERE codigo = 'LAVADO'
						""".formatted(ordenId));
			}
		}
		Flyway.configure().dataSource(url11, null, null)
			.locations("classpath:db/migration").load().migrate();
		try (Connection c = DriverManager.getConnection(url11);
				Statement s = c.createStatement()) {
			assertThat(estadoDe(s, ordenRecibida)).isEqualTo("RECIBIDO");
			assertThat(estadoDe(s, ordenProceso)).isEqualTo("EN_PROCESO");
			assertThat(estadoDe(s, ordenLista)).isEqualTo("COMPLETADO");
			assertThat(estadoDe(s, ordenEntregada)).isEqualTo("ENTREGADO");
			assertThat(estadoDe(s, ordenCancelada)).isEqualTo("RECIBIDO");
			assertThat(completadoDe(s, ordenLista)).isEqualTo(777L);
			assertThat(completadoDe(s, ordenEntregada)).isEqualTo(888L);
			assertThat(completadoDe(s, ordenRecibida)).isNull();
			assertThat(completadoDe(s, ordenCancelada)).isNull();
		}
	}

	private static long insertarOrdenEstado(Statement s, long clienteId, long usuarioId,
			String folio, String estado, long actualizadoAt) throws SQLException {
		s.executeUpdate("""
				INSERT INTO orden (folio, cliente_id, estado, creado_at, actualizado_at, creado_por)
				VALUES ('%s', %d, '%s', 1, %d, %d)
				""".formatted(folio, clienteId, estado, actualizadoAt, usuarioId));
		try (ResultSet rs = s.executeQuery("SELECT last_insert_rowid()")) {
			rs.next();
			return rs.getLong(1);
		}
	}

	private static String estadoDe(Statement s, long ordenId) throws SQLException {
		try (ResultSet rs = s.executeQuery(
				"SELECT estado FROM orden_item WHERE orden_id = " + ordenId)) {
			rs.next();
			return rs.getString(1);
		}
	}

	private static Long completadoDe(Statement s, long ordenId) throws SQLException {
		try (ResultSet rs = s.executeQuery(
				"SELECT completado_at FROM orden WHERE id = " + ordenId)) {
			rs.next();
			long valor = rs.getLong(1);
			return rs.wasNull() ? null : valor;
		}
	}

	@Test
	void migracionV6EsJavaSinChecksumYDelegaEnElReparador() throws SQLException {
		// ADR-048: V6 es una migración Java (BaseJavaMigration), así que no
		// tiene checksum de archivo que validar y su script es la clase.
		assertThat(consultarString(
				"SELECT script FROM flyway_schema_history WHERE version = '6'"))
			.contains("V6__normaliza_nombres_cliente");
		assertThat(contar("SELECT COUNT(*) FROM flyway_schema_history "
				+ "WHERE version = '6' AND checksum IS NULL")).isOne();
	}

	@Test
	void esquema_creaLasCatorceTablas() throws SQLException {
		assertThat(contar("""
				SELECT COUNT(*) FROM sqlite_master
				WHERE type = 'table' AND name NOT LIKE 'sqlite_%'
				  AND name <> 'flyway_schema_history'
				""")).isEqualTo(14);

		for (String tabla : TABLAS_FASE1) {
			assertThat(contar("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = '"
					+ tabla + "'")).as("tabla %s", tabla).isEqualTo(1);
		}
	}

	@Test
	void negocio_v3CreaLaTablaSinFilaInicial() throws SQLException {
		// ADR-045: la identidad la captura /setup, no la migración.
		assertThat(consultarLista("SELECT name FROM pragma_table_info('negocio')"))
			.containsExactly("id", "nombre", "direccion", "telefono", "lema",
					"actualizado_at");
		assertThat(contar("SELECT COUNT(*) FROM negocio")).isZero();
	}

	@Test
	void esquema_creaQuinceIndicesYDosTriggers() throws SQLException {
		// Los índices de la tabla de historial los crea Flyway, no V1
		List<String> indices = consultarLista("""
				SELECT name FROM sqlite_master
				WHERE type = 'index' AND sql IS NOT NULL AND name NOT LIKE 'flyway_%'
				ORDER BY name
				""");
		assertThat(indices).hasSize(15);
		assertThat(indices).contains("ix_cliente_nombre_norm");
		assertThat(indices).contains("ix_item_autorizado_pendiente", "ix_pago_orden");
		assertThat(contar("SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger'")).isEqualTo(2);
	}

	@Test
	void esquema_ticketAdmiteEstadoEnProcesoYColumnaClaimadoAt() throws SQLException {
		assertThat(consultarLista(
				"SELECT name FROM pragma_table_info('ticket_impresion')"))
			.containsExactly("id", "orden_id", "copia", "estado", "intentos",
					"claimado_at", "impreso_at", "usuario_id", "reimpresion_de", "creado_at");

		long ordenId = ordenDePrueba();
		insertarTicket(ordenId, "CONTROL", "EN_PROCESO", null);

		assertThat(contar("SELECT COUNT(*) FROM ticket_impresion WHERE estado = 'EN_PROCESO'"))
			.isOne();
		assertThatThrownBy(() -> insertarTicket(ordenId, "CANASTA", "VENCIDO", null))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("CHECK constraint failed");
	}

	// ------------------------------------------------------------ datos

	@Test
	void catalogo_inicialInsertaServiciosVariantesEmpleadasYPromocion() throws SQLException {
		// 14 de V2/V4 + PLANCHADO_ESPECIAL de V7 + TINTORERIA de V9; 21 +
		// la variante Único.
		assertThat(contar("SELECT COUNT(*) FROM servicio")).isEqualTo(16);
		assertThat(contar("SELECT COUNT(*) FROM servicio_variante")).isEqualTo(22);
		assertThat(contar("SELECT COUNT(*) FROM empleado")).isEqualTo(3);
		assertThat(contar("SELECT COUNT(*) FROM promocion")).isOne();
	}

	@Test
	void empleadas_tienenBanderasDeComisionYSueldoSinUsuario() throws SQLException {
		assertThat(consultarLista("""
				SELECT nombre FROM empleado
				WHERE es_comisionista = 1 AND recibe_sueldo = 1 AND usuario_id IS NULL
				ORDER BY nombre
				""")).containsExactly("Empleada 1", "Empleada 2");

		assertThat(consultarLista("""
				SELECT nombre FROM empleado
				WHERE es_comisionista = 1 AND recibe_sueldo = 0 AND usuario_id IS NULL
				""")).containsExactly("Empleada 3");
	}

	@ParameterizedTest(name = "{0} / {1} = {2} centavos")
	@CsvSource({
			"LAVADO, Normal, 2000",
			"EXPRESS, Normal, 3000",
			"SECADO, Normal, 1500",
			"EDREDON, Individual, 9000",
			"EDREDON, Matrimonial, 11000",
			"EDREDON, Kingsize, 12000",
			"EDRECOLCHA, Individual, 8000",
			"EDRECOLCHA, Matrimonial, 9000",
			"EDRECOLCHA, Kingsize, 10000",
			"COBERTOR, Individual, 8000",
			"COBERTOR, Matrimonial, 9000",
			"COBERTOR, Kingsize, 10000",
			"TENIS, Único, 10000",
			"CHAMARRA, Único, 10000",
			"ALMOHADA, Chica, 6000",
			"ALMOHADA, Grande, 8000",
			"MOCHILA, Único, 9000",
			// V7 (ADR-049): el planchado se cobra por tramos; sus variantes
			// solo cuentan unidades y su precio propio es cero. Extra-grande
			// sigue costando 6000 pero desactivada, porque nada se borra.
			"PLANCHADO, Normal, 0",
			"PLANCHADO, Grande, 0",
			"PLANCHADO, Extra-grande, 6000",
			"PLANCHADO_ESPECIAL, Único, 6000",
			// V9 (ADR-055): el tapete chico sube a $70.00.
			"TAPETE, Único, 7000"
	})
	void precios_todasLasVariantesCoincidenConLaLista(String codigo, String variante, int esperado)
			throws SQLException {
		assertThat(precioVariante(codigo, variante)).isEqualTo(esperado);
	}

	@Test
	void comisiones_dePlanchadoSon500_1000_3000() throws SQLException {
		assertThat(comisionVariante("PLANCHADO", "Normal")).isEqualTo(500);
		assertThat(comisionVariante("PLANCHADO", "Grande")).isEqualTo(1000);
		assertThat(comisionVariante("PLANCHADO", "Extra-grande")).isEqualTo(3000);
		assertThat(consultarInt("""
				SELECT es_grande FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND v.nombre = 'Grande'
				""")).isOne();
		assertThat(consultarInt("""
				SELECT es_extra_grande FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND v.nombre = 'Extra-grande'
				""")).isOne();
	}

	@Test
	void servicios_tienenMinimosYBanderasDeLaSpec() throws SQLException {
		assertThat(consultarInt(
				"SELECT minimo_gramos FROM servicio WHERE codigo = 'LAVADO'")).isEqualTo(5000);
		assertThat(consultarInt(
				"SELECT permite_promocion FROM servicio WHERE codigo = 'LAVADO'")).isOne();
		assertThat(consultarInt(
				"SELECT minimo_centavos FROM servicio WHERE codigo = 'SECADO'")).isEqualTo(7500);
		assertThat(consultarInt(
				"SELECT requiere_autorizacion FROM servicio WHERE codigo = 'COSTURA'")).isOne();
		assertThat(consultarInt(
				"SELECT minimo_centavos FROM servicio WHERE codigo = 'DOMICILIO'")).isEqualTo(3000);
		assertThat(consultarInt(
				"SELECT minimo_gramos FROM servicio WHERE codigo = 'EXPRESS'")).isEqualTo(5000);
	}

	@Test
	void catalogo_v4DejaDomicilioInactivoYV9LoReactivaConLaCalculadora() throws SQLException {
		// V4 lo dejó inactivo porque su calculadora por kilómetros no existía
		// (ADR-046); V9 lo reactiva con el panel de km (ADR-055). Nunca se
		// borra la fila.
		assertThat(contar("SELECT COUNT(*) FROM servicio WHERE codigo = 'DOMICILIO'")).isOne();
		assertThat(consultarInt("SELECT activo FROM servicio WHERE codigo = 'DOMICILIO'"))
			.isOne();
		assertThat(consultarInt(
				"SELECT minimo_centavos FROM servicio WHERE codigo = 'DOMICILIO'"))
			.isEqualTo(3000);
	}

	@Test
	void v9InsertaTintoreriaVariableSinBloqueoDeAutorizacion() throws SQLException {
		// ADR-055: genérica, precio variable y SIN autorización pendiente.
		assertThat(contar("SELECT COUNT(*) FROM servicio WHERE codigo = 'TINTORERIA'")).isOne();
		assertThat(consultarString(
				"SELECT tipo_calculo FROM servicio WHERE codigo = 'TINTORERIA'"))
			.isEqualTo("PRECIO_VARIABLE");
		assertThat(consultarInt(
				"SELECT requiere_autorizacion FROM servicio WHERE codigo = 'TINTORERIA'"))
			.isZero();
		assertThat(consultarInt("SELECT activo FROM servicio WHERE codigo = 'TINTORERIA'"))
			.isOne();
		// El orden va después de COSTURA sin colisionar y no trae variantes:
		// el monto lo captura el operador.
		assertThat(consultarInt("SELECT orden FROM servicio WHERE codigo = 'TINTORERIA'"))
			.isGreaterThan(consultarInt("SELECT orden FROM servicio WHERE codigo = 'COSTURA'"));
		assertThat(contar("""
				SELECT COUNT(*) FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = 'TINTORERIA'
				""")).isZero();
	}

	@Test
	void clientes_v5AgregaNombreNormalizadoObligatorio() throws SQLException {
		assertThat(consultarLista("SELECT name FROM pragma_table_info('cliente')"))
			.contains("nombre_normalizado");
		assertThat(consultarInt("""
				SELECT "notnull" FROM pragma_table_info('cliente')
				WHERE name = 'nombre_normalizado'
				""")).isOne();

		// El alta sin normalizar cae al valor por omisión: nunca queda NULL.
		long clienteId = insertarCliente();
		assertThat(consultarString("SELECT nombre_normalizado FROM cliente WHERE id = "
				+ clienteId)).isEmpty();
	}

	@Test
	void clientes_v5NormalizaElNombreParaBuscarSinAcentos() throws SQLException {
		ejecutar("""
				INSERT INTO cliente (nombre, nombre_normalizado, telefono,
					telefono_normalizado, creado_at, actualizado_at)
				VALUES ('María Fernández', 'maria fernandez', '5551234567', '5551234567', 1, 1)
				""");

		assertThat(contar("""
				SELECT COUNT(*) FROM cliente
				WHERE activo = 1 AND nombre_normalizado LIKE '%maria%'
				""")).isOne();
		assertThat(contar("""
				SELECT COUNT(*) FROM cliente
				WHERE activo = 1 AND telefono_normalizado LIKE '%1234567%'
				""")).isOne();
	}

	@Test
	void promocion_deMiercolesEstaConfigurada() throws SQLException {
		assertThat(consultarInt("SELECT COUNT(*) FROM promocion p "
				+ "JOIN servicio s ON s.id = p.servicio_id "
				+ "WHERE p.dia_semana = 3 AND s.codigo = 'LAVADO' "
				+ "AND p.precio_promocional_kg_centavos = 1800 "
				+ "AND p.requiere_pago_anticipado = 1 "
				+ "AND p.vigente_desde = '2026-01-01' AND p.vigente_hasta IS NULL "
				+ "AND p.activo = 1")).isOne();
	}

	// ----------------------------------------------------- V7: planchado

	@Test
	void planchado_v7CreaLosDoceTramosDeLaSpec() throws SQLException {
		assertThat(consultarLista("""
				SELECT desde || '=' || precio_total_centavos FROM servicio_tramo t
				JOIN servicio s ON s.id = t.servicio_id
				WHERE s.codigo = 'PLANCHADO' ORDER BY t.desde
				""")).containsExactly(
				"1=1500", "2=3000", "3=4500", "4=6000", "5=7500", "6=7000",
				"7=8500", "8=10000", "9=11500", "10=12000", "11=13500", "12=12000");
		// Cada tramo cubre exactamente su cantidad (desde = hasta) y está activo.
		assertThat(contar("""
				SELECT COUNT(*) FROM servicio_tramo t
				JOIN servicio s ON s.id = t.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND t.desde <> t.hasta
				""")).isZero();
		assertThat(contar("""
				SELECT COUNT(*) FROM servicio_tramo t
				JOIN servicio s ON s.id = t.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND t.activo = 0
				""")).isZero();
	}

	@Test
	void planchado_v7LaTablaDeTramosRechazaPrecioCeroYDuplicados() {
		// El CHECK del DDL y el UNIQUE (servicio_id, desde) defienden la tabla
		// aunque alguien escriba fuera del servicio que valida la aplicación.
		assertThatThrownBy(() -> ejecutar("""
				INSERT INTO servicio_tramo (servicio_id, desde, hasta, precio_total_centavos)
				VALUES ((SELECT id FROM servicio WHERE codigo = 'PLANCHADO'), 13, 13, 0)
				"""))
			.isInstanceOf(SQLException.class);

		assertThatThrownBy(() -> ejecutar("""
				INSERT INTO servicio_tramo (servicio_id, desde, hasta, precio_total_centavos)
				VALUES ((SELECT id FROM servicio WHERE codigo = 'PLANCHADO'), 1, 1, 1500)
				"""))
			.isInstanceOf(SQLException.class);
	}

	@Test
	void planchado_v7LasVariantesSoloCuentanUnidades() throws SQLException {
		assertThat(consultarInt("""
				SELECT v.unidades_tramo FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND v.nombre = 'Normal'
				""")).isOne();
		assertThat(consultarInt("""
				SELECT v.unidades_tramo FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND v.nombre = 'Grande'
				""")).isEqualTo(2);
		// Su precio propio queda en cero: el precio lo pone la tabla de tramos.
		assertThat(precioVariante("PLANCHADO", "Normal")).isZero();
		assertThat(precioVariante("PLANCHADO", "Grande")).isZero();
		// La columna no admite valores no positivos.
		assertThatThrownBy(() -> ejecutar("""
				UPDATE servicio_variante SET unidades_tramo = 0
				WHERE nombre = 'Normal'
					AND servicio_id = (SELECT id FROM servicio WHERE codigo = 'PLANCHADO')
				"""))
			.isInstanceOf(SQLException.class);
	}

	@Test
	void planchado_v7DesactivaExtraGrandeSinBorrarla() throws SQLException {
		// ADR-046: nada se borra. La pieza pasa a PLANCHADO_ESPECIAL.
		assertThat(contar("SELECT COUNT(*) FROM servicio_variante v "
				+ "JOIN servicio s ON s.id = v.servicio_id "
				+ "WHERE s.codigo = 'PLANCHADO' AND v.nombre = 'Extra-grande'")).isOne();
		assertThat(consultarInt("""
				SELECT v.activo FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = 'PLANCHADO' AND v.nombre = 'Extra-grande'
				""")).isZero();
		assertThat(precioVariante("PLANCHADO", "Extra-grande")).isEqualTo(6000);
	}

	@Test
	void planchado_v7CreaElServicioEspecialAparte() throws SQLException {
		assertThat(consultarInt("""
				SELECT COUNT(*) FROM servicio
				WHERE codigo = 'PLANCHADO_ESPECIAL' AND nombre = 'Planchado especial'
				  AND tipo_calculo = 'POR_PIEZA' AND activo = 1 AND orden = 15
				""")).isOne();
		assertThat(precioVariante("PLANCHADO_ESPECIAL", "Único")).isEqualTo(6000);
		assertThat(comisionVariante("PLANCHADO_ESPECIAL", "Único")).isEqualTo(3000);
		// El especial no tiene tramos: no cuenta para el descuento por cantidad.
		assertThat(contar("SELECT COUNT(*) FROM servicio_tramo t "
				+ "JOIN servicio s ON s.id = t.servicio_id "
				+ "WHERE s.codigo = 'PLANCHADO_ESPECIAL'")).isZero();
	}

	// ------------------------------------------------------- integridad

	@Test
	void integridad_foreignKeyCheckNoReportaViolaciones() throws SQLException {
		try (Connection c = conexion(); Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("PRAGMA foreign_key_check")) {
			assertThat(rs.next()).as("sin violaciones de llave foránea").isFalse();
		}
	}

	@Test
	void integridad_seRechazaOrdenConClienteInexistente() throws SQLException {
		long usuarioId = insertarUsuario("operadora");

		assertThatThrownBy(() -> ejecutar("""
				INSERT INTO orden (folio, cliente_id, estado, creado_at, actualizado_at, creado_por)
				VALUES ('LAV-2026-000099', 999999, 'RECIBIDA', 1, 1, %d)
				""".formatted(usuarioId)))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("FOREIGN KEY");
	}

	@Test
	void integridad_laUrlDeProduccionActivaLasLlavesForaneas() throws SQLException {
		String urlProduccion = "jdbc:sqlite:" + temp.resolve("produccion.db")
				+ "?journal_mode=WAL&synchronous=FULL&foreign_keys=on&busy_timeout=5000";
		Flyway.configure()
			.dataSource(urlProduccion, null, null)
			.locations("classpath:db/migration")
			.load()
			.migrate();

		try (Connection c = DriverManager.getConnection(urlProduccion);
				Statement s = c.createStatement()) {
			assertThatThrownBy(() -> s.executeUpdate("""
					INSERT INTO orden (folio, cliente_id, estado, creado_at, actualizado_at, creado_por)
					VALUES ('LAV-2026-000098', 999999, 'RECIBIDA', 1, 1, 999999)
					"""))
				.isInstanceOf(SQLException.class)
				.hasMessageContaining("FOREIGN KEY");
		}
	}

	@Test
	void auditoria_rechazaUpdateYDelete() throws SQLException {
		insertarEvento();

		assertThatThrownBy(() -> ejecutar(
				"UPDATE evento_auditoria SET accion = 'TAMPERED' WHERE id = 1"))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("append-only");

		assertThatThrownBy(() -> ejecutar("DELETE FROM evento_auditoria WHERE id = 1"))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("append-only");

		assertThat(contar("SELECT COUNT(*) FROM evento_auditoria")).isOne();
	}

	@Test
	void unicidad_seRechazaUsernameDuplicado() throws SQLException {
		insertarUsuario("operadora");

		assertThatThrownBy(() -> insertarUsuario("operadora"))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("UNIQUE constraint failed");

		// COLLATE NOCASE: no distingue mayúsculas
		assertThatThrownBy(() -> insertarUsuario("OPERADORA"))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("UNIQUE constraint failed");
	}

	@Test
	void unicidad_seRechazaFolioDuplicado() throws SQLException {
		long usuarioId = insertarUsuario("operadora");
		long clienteId = insertarCliente();
		insertarOrden(clienteId, usuarioId, "LAV-2026-000001");

		assertThatThrownBy(() -> insertarOrden(clienteId, usuarioId, "LAV-2026-000001"))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("UNIQUE constraint failed");
	}

	@Test
	void unicidad_seRechazaSegundoTicketOriginalPeroPermiteReimpresion() throws SQLException {
		long usuarioId = insertarUsuario("operadora");
		long clienteId = insertarCliente();
		long ordenId = insertarOrden(clienteId, usuarioId, "LAV-2026-000002");
		insertarTicket(ordenId, "CLIENTE", "PENDIENTE", null);

		assertThatThrownBy(() -> insertarTicket(ordenId, "CLIENTE", "PENDIENTE", null))
			.isInstanceOf(SQLException.class)
			.hasMessageContaining("UNIQUE constraint failed");

		// La reimpresión no está limitada por el índice parcial
		long originalId = consultarInt(
				"SELECT id FROM ticket_impresion WHERE orden_id = " + ordenId
						+ " AND copia = 'CLIENTE'");
		insertarTicket(ordenId, "CLIENTE", "PENDIENTE", originalId);
		assertThat(contar("SELECT COUNT(*) FROM ticket_impresion")).isEqualTo(2);
	}

	// --------------------------------------------------------- helpers

	private int precioVariante(String codigoServicio, String variante) throws SQLException {
		return consultarInt("""
				SELECT v.precio_centavos FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = '%s' AND v.nombre = '%s'
				""".formatted(codigoServicio, variante));
	}

	private int comisionVariante(String codigoServicio, String variante) throws SQLException {
		return consultarInt("""
				SELECT v.precio_comision_centavos FROM servicio_variante v
				JOIN servicio s ON s.id = v.servicio_id
				WHERE s.codigo = '%s' AND v.nombre = '%s'
				""".formatted(codigoServicio, variante));
	}

	private long ordenDePrueba() throws SQLException {
		long usuarioId = insertarUsuario("operadora");
		long clienteId = insertarCliente();
		return insertarOrden(clienteId, usuarioId, "LAV-2026-000003");
	}

}
