package com.lavacontrol.pruebas;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.nio.file.Path;

/**
 * Registra un archivo SQLite real (nunca {@code :memory:}) para las pruebas
 * que necesitan persistencia entre métodos: se crea en el directorio temporal
 * de JUnit y se borra al terminar la clase.
 *
 * <p>Se usan los mismos pragmas de producción (WAL, {@code synchronous=FULL},
 * claves foráneas y {@code busy_timeout}) para que el comportamiento de
 * concurrencia y de integridad sea el mismo que el del sistema real.</p>
 */
public final class BaseDeDatosPrueba {

	private BaseDeDatosPrueba() {
	}

	/** Url JDBC del archivo temporal, en el formato que espera SQLite. */
	public static String url(Path directorio) {
		String ruta = directorio.toAbsolutePath().toString().replace('\\', '/');
		return "jdbc:sqlite:" + ruta + "/prueba.db"
				+ "?journal_mode=WAL&synchronous=FULL&foreign_keys=on&busy_timeout=5000";
	}

	/** La registra como propiedad dinámica de Spring para la clase de prueba. */
	public static void registrar(DynamicPropertyRegistry registro, Path directorio) {
		registro.add("spring.datasource.url", () -> url(directorio));
	}

}
