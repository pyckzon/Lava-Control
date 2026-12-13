package com.lavacontrol.identity.web;

import com.lavacontrol.ticket.LavaPrintProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Pantalla de soporte (spec §14): versión del programa, estado de la base y
 * configuración de la impresora. <strong>Sin PII</strong>: no muestra nombres,
 * teléfonos, folios ni importes, solo lo que un técnico necesita para
 * diagnosticar la PC (ADR-054).
 *
 * <p>Vive en {@code identity.web} junto a Panel y Login, como las demás
 * pantallas de acceso; lee la configuración de impresión de {@code ticket}
 * solo para mostrarla, sin escribir en ese módulo.</p>
 */
@Controller
@RequestMapping("/soporte")
public class SoporteController {

	private static final String VERIFICAR_BASE = "SELECT 1";

	private static final String ULTIMA_MIGRACION = "SELECT version FROM flyway_schema_history "
			+ "WHERE success = 1 ORDER BY installed_rank DESC LIMIT 1";

	private final JdbcClient base;

	private final LavaPrintProperties impresion;

	public SoporteController(JdbcClient base, LavaPrintProperties impresion) {
		this.base = base;
		this.impresion = impresion;
	}

	@GetMapping
	public String estado(Model modelo) {
		modelo.addAttribute("version", version());
		modelo.addAttribute("baseDisponible", baseDisponible());
		modelo.addAttribute("esquema", esquema());
		modelo.addAttribute("impresion", impresion);
		return "soporte";
	}

	/**
	 * Versión del manifiesto del jar empaquetado. En desarrollo (clases desde
	 * el classpath) no hay manifiesto y se muestra el texto explícito, nunca
	 * una versión inventada.
	 */
	private static String version() {
		String version = SoporteController.class.getPackage().getImplementationVersion();
		return (version == null || version.isBlank())
				? "sin empaquetar (ejecución de desarrollo)" : version;
	}

	private boolean baseDisponible() {
		try {
			base.sql(VERIFICAR_BASE).query(Integer.class).single();
			return true;
		}
		catch (DataAccessException e) {
			return false;
		}
	}

	/** Última migración aplicada; sin historial se informa «sin aplicar». */
	private String esquema() {
		try {
			String version = base.sql(ULTIMA_MIGRACION).query(String.class).optional()
				.orElse(null);
			return version == null ? "sin aplicar" : "V" + version;
		}
		catch (DataAccessException e) {
			return "sin aplicar";
		}
	}

}
