package com.lavacontrol.clientes;

import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reparación de {@code nombre_normalizado} (ADR-048) contra SQLite en archivo.
 *
 * <p>Simula el backfill de {@code V5} ({@code lower()} de SQLite, que no quita
 * acentos) y comprueba que el reparador que ejecuta la migración {@code V6}
 * deja la fila con la misma regla que la aplicación, la encuentra la búsqueda
 * sin acentos y no vuelve a tocar nada en una segunda pasada.</p>
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class NormalizacionClienteTest {

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private ClienteService clientes;

	@Test
	void repararRecalculaNombresDeV5YEsIdempotente() throws Exception {
		String url = BaseDeDatosPrueba.url(directorio);
		try (Connection conexion = DriverManager.getConnection(url)) {
			// Lo que habría dejado el `UPDATE ... lower(nombre)` de V5.
			insertarCliente(conexion, "María Fernanda", "maría fernanda", "555 111 2026",
					"5551112026");
			// Esta otra ya estaba bien: no debe cambiar.
			insertarCliente(conexion, "Pedro Ruiz", "pedro ruiz", "555 111 2027", "5551112027");

			assertThat(clientes.buscar("maria")).extracting(Cliente::nombre)
				.doesNotContain("María Fernanda");

			ReparadorNombreNormalizado reparador = new ReparadorNombreNormalizado();

			assertThat(reparador.reparar(conexion)).isEqualTo(1);

			assertThat(nombreNormalizado(conexion, "María Fernanda")).isEqualTo("maria fernanda");
			assertThat(nombreNormalizado(conexion, "Pedro Ruiz")).isEqualTo("pedro ruiz");
			assertThat(clientes.buscar("maria")).extracting(Cliente::nombre)
				.contains("María Fernanda");

			assertThat(reparador.reparar(conexion)).isZero();
		}
	}

	private static void insertarCliente(Connection conexion, String nombre,
			String nombreNormalizado, String telefono, String telefonoNormalizado)
			throws SQLException {
		try (PreparedStatement insercion = conexion.prepareStatement("""
				INSERT INTO cliente (nombre, nombre_normalizado, telefono, telefono_normalizado,
					direccion, notas, creado_at, actualizado_at)
				VALUES (?, ?, ?, ?, '', '', 1, 1)
				""")) {
			insercion.setString(1, nombre);
			insercion.setString(2, nombreNormalizado);
			insercion.setString(3, telefono);
			insercion.setString(4, telefonoNormalizado);
			insercion.executeUpdate();
		}
	}

	private static String nombreNormalizado(Connection conexion, String nombre)
			throws SQLException {
		try (PreparedStatement consulta = conexion.prepareStatement(
				"SELECT nombre_normalizado FROM cliente WHERE nombre = ?")) {
			consulta.setString(1, nombre);
			try (ResultSet resultado = consulta.executeQuery()) {
				assertThat(resultado.next()).as("cliente %s", nombre).isTrue();
				return resultado.getString(1);
			}
		}
	}

}
