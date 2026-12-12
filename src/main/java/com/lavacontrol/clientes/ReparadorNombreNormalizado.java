package com.lavacontrol.clientes;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Recalcula {@code nombre_normalizado} con exactamente la misma regla que la
 * aplicación ({@link NormalizadorNombre#normalizar(String)}, ADR-048).
 *
 * <p>El backfill de {@code V5} usó {@code lower()} de SQLite, que no quita
 * acentos: una fila con "María Fernanda" quedaba como "maría fernanda" y la
 * búsqueda sin acentos no la encontraba. La migración {@code V6} ejecuta este
 * reparador una sola vez sobre todas las filas.</p>
 *
 * <p>Es idempotente: solo actualiza las filas cuyo valor difiere y una segunda
 * ejecución devuelve {@code 0}. Usa {@link PreparedStatement} con parámetros
 * porque la conexión la administra Flyway, fuera del {@code JdbcClient} de la
 * aplicación; ningún dato se concatena en el SQL.</p>
 */
public class ReparadorNombreNormalizado {

	/**
	 * Repara todas las filas de {@code cliente}.
	 *
	 * @param conexion conexión abierta sobre la base que contiene la tabla
	 * @return cuántas filas cambiaron (0 si ya estaban bien)
	 */
	public int reparar(Connection conexion) throws SQLException {
		List<Fila> filas = leerTodo(conexion);
		int cambiadas = 0;
		try (PreparedStatement actualizacion = conexion.prepareStatement(
				"UPDATE cliente SET nombre_normalizado = ? WHERE id = ?")) {
			for (Fila fila : filas) {
				String esperado = NormalizadorNombre.normalizar(fila.nombre());
				if (Objects.equals(esperado, fila.nombreNormalizado())) {
					continue;
				}
				actualizacion.setString(1, esperado);
				actualizacion.setLong(2, fila.id());
				cambiadas += actualizacion.executeUpdate();
			}
		}
		return cambiadas;
	}

	private static List<Fila> leerTodo(Connection conexion) throws SQLException {
		List<Fila> filas = new ArrayList<>();
		try (Statement consulta = conexion.createStatement();
				ResultSet resultado = consulta.executeQuery(
						"SELECT id, nombre, nombre_normalizado FROM cliente")) {
			while (resultado.next()) {
				filas.add(new Fila(resultado.getLong("id"), resultado.getString("nombre"),
						resultado.getString("nombre_normalizado")));
			}
		}
		return filas;
	}

	/** Una fila de la tabla, solo lo que el reparador necesita. */
	private record Fila(long id, String nombre, String nombreNormalizado) {
	}

}
