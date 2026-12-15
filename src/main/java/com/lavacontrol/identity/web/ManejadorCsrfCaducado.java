package com.lavacontrol.identity.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

/**
 * Acceso denegado por <strong>CSRF</strong> (ADR-059): el {@code CsrfFilter}
 * maneja el token inválido con su propio {@code accessDeniedHandler} —por
 * defecto {@code sendError(403)}, que el contenedor resolvía como página de
 * error de Boot (JSON con {@code status}999 en el prototipo)— <strong>antes</strong>
 * de que {@code ExceptionTranslationFilter} pueda traducirlo. Aquí la
 * respuesta es deliberada: se redirige al login con el aviso correspondiente.
 *
 * <ul>
 *   <li>POST al propio {@code /login} con el token de otra sesión →
 *       {@code /login?csrf}.</li>
 *   <li>Cualquier otro POST (autenticado o no) con token rancio →
 *       {@code /login?expired}.</li>
 * </ul>
 *
 * <p>El token sigue rechazándose: este manejador solo pinta la respuesta —
 * nunca autentica ni ejecuta la acción— y nunca responde JSON ni999. Se
 * registra en {@link SecurityConfig} sobre el filtro de la cadena.</p>
 */
public class ManejadorCsrfCaducado implements AccessDeniedHandler {

	@Override
	public void handle(HttpServletRequest solicitud, HttpServletResponse respuesta,
			AccessDeniedException excepcion) throws IOException {
		// Solo el navegador recibe el redirect; el resto (scripts, pruebas,
		// clientes API) conserva un403 claro que la página amigable del
		// contenedor pinta en español — nunca JSON ni status999 (ADR-059).
		String acepta = solicitud.getHeader("Accept");
		if (acepta == null || !acepta.toLowerCase(java.util.Locale.ROOT).contains("text/html")) {
			respuesta.sendError(HttpServletResponse.SC_FORBIDDEN, "Token CSRF inválido");
			return;
		}
		String destino = solicitud.getRequestURI()
			.equals(solicitud.getContextPath() + "/login") ? "/login?csrf" : "/login?expired";
		respuesta.sendRedirect(respuesta.encodeRedirectURL(destino));
	}

}
