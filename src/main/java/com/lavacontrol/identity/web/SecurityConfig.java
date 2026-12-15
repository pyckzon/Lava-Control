package com.lavacontrol.identity.web;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.session.HttpSessionEventPublisher;

/**
 * Cadena de filtros de seguridad (spec §12 y §16.3).
 *
 * <ul>
 *   <li>Formulario propio en {@code /login}, logout por POST.</li>
 *   <li>CSRF activo en todos los POST.</li>
 *   <li>La matriz de roles se declara de forma explícita, en el orden en que
 *       se evalúa: públicos → soporte → administrador → Panel → autenticado.</li>
 *   <li>Tras el login, Soporte aterriza en {@code /soporte} y el resto en
 *       {@code /} (ADR-054).</li>
 *   <li>Sesiones concurrentes: una por usuario; la segunda expulsa a la
 *       primera ({@code maxSessionsPreventsLogin(false)}) y redirige a
 *       {@code /login?expired}.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

	/**
	 * El {@link SessionRegistry} se inyecta de forma explícita en la cadena de
	 * filtros: debe ser exactamente el mismo bean que usa
	 * {@link com.lavacontrol.identity.UsuarioService} para expirar sesiones al
	 * resetear una contraseña o desactivar un usuario.
	 */
	@Bean
	SecurityFilterChain seguridad(HttpSecurity http, SessionRegistry registroDeSesiones)
			throws Exception {
		http
			.authorizeHttpRequests(autorizaciones -> autorizaciones
				.requestMatchers("/login", "/setup", "/css/**", "/js/**", "/vendor/**",
						"/favicon.ico")
				.permitAll()
				.requestMatchers("/actuator/health")
				.permitAll()
				// Página de error amigable: accesible sin sesión, solo lee los
				// atributos que pone el contenedor en el dispatch (ADR-059).
				.requestMatchers("/error/amigable")
				.permitAll()
				.requestMatchers("/soporte/**")
				.hasAnyRole("SOPORTE", "ADMINISTRADOR")
				// Operador y administrador; Soporte queda fuera aunque `/**` sea
				// "autenticado" (ADR-047, spec §12).
				.requestMatchers("/clientes", "/clientes/**")
				.hasAnyRole("OPERADOR", "ADMINISTRADOR")
				.requestMatchers("/catalogo", "/catalogo/**", "/usuarios", "/usuarios/**",
						"/auditoria", "/auditoria/**", "/autorizaciones", "/autorizaciones/**",
						"/negocio", "/negocio/**")
				.hasRole("ADMINISTRADOR")
				.requestMatchers(HttpMethod.POST, "/ordenes/*/cancelar")
				.hasRole("ADMINISTRADOR")
				.requestMatchers(HttpMethod.POST, "/ordenes/*/reproceso")
				.hasRole("ADMINISTRADOR")
				// Soporte no ve órdenes (spec §12); el servicio además
				// revalida el rol (ADR-041, defensa en profundidad).
				.requestMatchers("/ordenes", "/ordenes/**")
				.hasAnyRole("OPERADOR", "ADMINISTRADOR")
				// El Panel es para operador y administrador: Soporte recibe 403
				// y aterriza en /soporte (ADR-054, spec §12).
				.requestMatchers("/")
				.hasAnyRole("OPERADOR", "ADMINISTRADOR")
				.anyRequest()
				.authenticated())
			.formLogin(formulario -> formulario
				.loginPage("/login")
				.loginProcessingUrl("/login")
				// Soporte va a /soporte; el resto conserva la ruta guardada o /.
				.successHandler(new DestinoPostAcceso())
				.failureUrl("/login?error")
				.permitAll())
			.logout(cierre -> cierre
				.logoutUrl("/logout")
				.logoutSuccessUrl("/login?logout")
				.permitAll())
			.sessionManagement(sesiones -> sesiones
				.maximumSessions(1)
				.maxSessionsPreventsLogin(false)
				.expiredUrl("/login?expired")
				.sessionRegistry(registroDeSesiones));
		SecurityFilterChain cadena = http.build();
		// ADR-059: el CsrfFilter usa su PROPIO accessDeniedHandler y nunca
		// llega a ExceptionTranslationFilter; sin este registro, un token
		// rancio se resolvía con sendError(403) → página de error de Boot
		// (JSON con status999 en el prototipo). El token sigue rechazándose:
		// el manejador solo cambia la respuesta por un redirect al login.
		ManejadorCsrfCaducado manejoCsrf = new ManejadorCsrfCaducado();
		for (jakarta.servlet.Filter filtro : cadena.getFilters()) {
			if (filtro instanceof CsrfFilter csrf) {
				csrf.setAccessDeniedHandler(manejoCsrf);
			}
		}
		return cadena;
	}

	/** BCrypt con fuerza 12 (spec §6). */
	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder(12);
	}

	/** Registro que respalda el control de sesiones concurrentes. */
	@Bean
	SessionRegistry registroDeSesiones() {
		return new SessionRegistryImpl();
	}

	/** Publica la creación y destrucción de sesiones HTTP al contexto. */
	@Bean
	HttpSessionEventPublisher publicadorDeSesiones() {
		return new HttpSessionEventPublisher();
	}

}
