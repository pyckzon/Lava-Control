package com.lavacontrol.identity.audit;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Eventos de acceso exigidos por la spec §13: {@code LOGIN_OK},
 * {@code LOGIN_FALLO} y {@code LOGOUT}.
 *
 * <p>Se suscriben a los eventos que publica Spring Security durante el filtro
 * de formulario, de modo que el registro ocurre exactamente en el momento del
 * intento de acceso, sin que cada controlador tenga que llamar a la
 * auditoría.</p>
 *
 * <p><strong>Excepción deliberada a "no tragarse errores":</strong> aquí sí se
 * captura y se registra en el log cualquier fallo del evento de auditoría. La
 * razón es que un problema de auditoría no puede impedir que un usuario
 * inicie o cierre sesión: el sistema se quedaría sin poder operar por una
 * tabla de bitácora. El fallo queda visible en la bitácora de la aplicación
 * ({@code ERROR}) para que el administrador lo detecte; el login y el logout
 * continúan igual. Ningún otro código de la aplicación traga errores de esta
 * forma.</p>
 *
 * <p>Reglas de contenido (spec §13):</p>
 * <ul>
 *   <li>{@code LOGIN_OK}: entidad {@code USUARIO}, id del usuario como
 *       {@code entidad_id} y como {@code actor_id}; en {@code despues} solo
 *       {@code username} y {@code rol}. Nunca la contraseña, ni siquiera
 *       hasheada.</li>
 *   <li>{@code LOGIN_FALLO}: {@code actor_id} nulo (la cadena lo firma como
 *       cadena vacía), {@code entidad_id} con el username intentado y
 *       {@code despues} con ese username. No distingue entre usuario
 *       inexistente y desactivado: ambos llegan como
 *       {@code BadCredentialsException} y se trata igual, igual que la
 *       respuesta HTTP.</li>
 *   <li>{@code LOGOUT}: id del usuario en {@code entidad_id} y en
 *       {@code actor_id}.</li>
 * </ul>
 */
@Component
public class EventosAcceso {

	static final String ACCION_LOGIN_OK = "LOGIN_OK";
	static final String ACCION_LOGIN_FALLO = "LOGIN_FALLO";
	static final String ACCION_LOGOUT = "LOGOUT";

	private static final Logger BITACORA = LoggerFactory.getLogger(EventosAcceso.class);
	private static final String ENTIDAD = "USUARIO";

	private final AuditoriaService auditoria;
	private final UsuarioRepository usuarios;

	public EventosAcceso(AuditoriaService auditoria, UsuarioRepository usuarios) {
		this.auditoria = auditoria;
		this.usuarios = usuarios;
	}

	/** Autenticación correcta: deja LOGIN_OK con el id real del usuario. */
	@EventListener
	public void accesoCorrecto(AuthenticationSuccessEvent evento) {
		String username = evento.getAuthentication().getName();
		try {
			Usuario usuario = usuarios.porUsername(username).orElse(null);
			if (usuario == null) {
				// No debería ocurrir: el usuario acaba de autenticarse.
				BITACORA.warn("LOGIN_OK sin usuario correspondiente para '{}'", username);
				return;
			}
			auditoria.registrar(ENTIDAD, String.valueOf(usuario.id()), ACCION_LOGIN_OK,
					usuario.id(), null,
					Map.of("username", usuario.username(), "rol", usuario.rol().name()));
		}
		catch (RuntimeException e) {
			BITACORA.error("No se pudo registrar LOGIN_OK para '{}'", username, e);
		}
	}

	/**
	 * Intento de acceso fallido. Se escucha la clase base para cubrir también
	 * el caso de usuario inexistente: con {@code hideUserNotFoundExceptions}
	 * (valor por defecto) ese caso llega como {@code BadCredentialsException}
	 * y no se distingue del resto.
	 */
	@EventListener
	public void accesoFallido(AbstractAuthenticationFailureEvent evento) {
		String username = nombreIntentado(evento);
		try {
			auditoria.registrar(ENTIDAD, username, ACCION_LOGIN_FALLO, null, null,
					Map.of("username", username));
		}
		catch (RuntimeException e) {
			BITACORA.error("No se pudo registrar LOGIN_FALLO para '{}'", username, e);
		}
	}

	/** Cierre de sesión: deja LOGOUT con el id del usuario que salió. */
	@EventListener
	public void cierreDeSesion(LogoutSuccessEvent evento) {
		String username = evento.getAuthentication().getName();
		try {
			Usuario usuario = usuarios.porUsername(username).orElse(null);
			if (usuario == null) {
				BITACORA.warn("LOGOUT sin usuario correspondiente para '{}'", username);
				return;
			}
			auditoria.registrar(ENTIDAD, String.valueOf(usuario.id()), ACCION_LOGOUT,
					usuario.id(), null, null);
		}
		catch (RuntimeException e) {
			BITACORA.error("No se pudo registrar LOGOUT para '{}'", username, e);
		}
	}

	/** Username intentado; nunca la contraseña (no forma parte del evento). */
	private static String nombreIntentado(AbstractAuthenticationFailureEvent evento) {
		String username = evento.getAuthentication().getName();
		return username == null ? "" : username;
	}

}
