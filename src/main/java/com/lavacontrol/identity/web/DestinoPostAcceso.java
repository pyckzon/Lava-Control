package com.lavacontrol.identity.web;

import com.lavacontrol.identity.Rol;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SavedRequestAwareAuthenticationSuccessHandler;

import java.io.IOException;

/**
 * Destino tras iniciar sesión (spec §12, ADR-054): Soporte aterriza en
 * {@code /soporte}, porque el Panel ({@code /}) no está autorizado para su
 * rol; Operador y Administrador conservan el comportamiento anterior —la ruta
 * que intentaron abrir si la había, o {@code /}—.
 *
 * <p>Se ignora la ruta guardada solo para Soporte: cualquier pantalla que
 * pueda abrir un técnico es {@code /soporte}, y pedir otra terminaría en
 * 403.</p>
 */
public class DestinoPostAcceso extends SavedRequestAwareAuthenticationSuccessHandler {

	/** Pantalla de diagnóstico: única opción de aterrizaje de Soporte. */
	public static final String DESTINO_SOPORTE = "/soporte";

	public DestinoPostAcceso() {
		setDefaultTargetUrl("/");
	}

	@Override
	public void onAuthenticationSuccess(HttpServletRequest peticion, HttpServletResponse respuesta,
			Authentication autenticacion) throws IOException, ServletException {
		if (esSoporte(autenticacion)) {
			respuesta.sendRedirect(peticion.getContextPath() + DESTINO_SOPORTE);
			return;
		}
		super.onAuthenticationSuccess(peticion, respuesta, autenticacion);
	}

	private static boolean esSoporte(Authentication autenticacion) {
		return autenticacion != null && autenticacion.getAuthorities() != null
				&& autenticacion.getAuthorities().stream()
					.anyMatch(autoridad -> Rol.SOPORTE.autoridad()
						.equals(autoridad.getAuthority()));
	}

}
