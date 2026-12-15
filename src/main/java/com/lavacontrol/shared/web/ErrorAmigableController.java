package com.lavacontrol.shared.web;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Página de error amigable (ADR-059): destino de las páginas de error
 * registradas en {@link PaginasDeError}. Traduce el estado —o la excepción—
 * del dispatch a un título y un mensaje en español llano, sin filtrar
 * detalles internos, y reutiliza la vista {@code error} con su enlace al
 * panel.
 *
 * <p>Si el error viene de un endpoint de {@code /actuator}, se reenvía a
 * {@code /error} para que esos clientes sigan recibiendo su JSON (ADR-059).</p>
 */
@Controller
public class ErrorAmigableController {

	@GetMapping("/error/amigable")
	public String pagina(HttpServletRequest solicitud, HttpServletResponse respuesta,
			Model modelo) {
		String origen = (String) solicitud.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
		if (origen != null && origen.startsWith(solicitud.getContextPath() + "/actuator")) {
			return "forward:/error";
		}
		Integer estado = (Integer) solicitud.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
		if (estado == null || estado < 100 || estado > 599) {
			// Dispatch sin atributo de estado o con un código fuera del rango
			// HTTP válido: la página asume 500 en lugar de propagar un estado
			// inválido al contenedor.
			estado = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
		}
		// El dispatch del contenedor ya trae el estado; se reafirma para que
		// la respuesta sea la misma si se llega aquí por otra vía.
		respuesta.setStatus(estado);
		modelo.addAttribute("titulo", tituloDe(estado));
		modelo.addAttribute("mensaje", mensajeDe(estado));
		return "error";
	}

	private static String tituloDe(int estado) {
		if (estado == HttpServletResponse.SC_NOT_FOUND) {
			return "Página no encontrada";
		}
		if (estado == HttpServletResponse.SC_FORBIDDEN) {
			return "Sin permiso";
		}
		return "Algo salió mal";
	}

	private static String mensajeDe(int estado) {
		if (estado == HttpServletResponse.SC_NOT_FOUND) {
			return "La página que busca no existe o cambió de dirección.";
		}
		if (estado == HttpServletResponse.SC_FORBIDDEN) {
			return "No tiene permiso para ver esta pantalla.";
		}
		return "Ocurrió un problema inesperado. Vuelva a intentarlo; si continúa, "
				+ "avise al administrador.";
	}

}
