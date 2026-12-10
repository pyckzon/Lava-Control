package com.lavacontrol.identity.web;

import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.negocio.NegocioService;
import com.lavacontrol.shared.LavaBusinessProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Datos que toda pantalla necesita: quién tiene la sesión (nombre y banderas
 * de rol para el menú) y la identidad del negocio. Se agrega a todos los
 * modelos desde un solo lugar, sin que cada controlador lo repita.
 *
 * <p>La identidad sale de {@link NegocioService#efectivo()}, nunca de las
 * properties: lo capturado en el setup es lo que se muestra (ADR-045). La
 * zona horaria sí sigue en configuración, porque no es un dato capturado.</p>
 */
@ControllerAdvice
public class ModeloGlobal {

	private final UsuarioRepository usuarios;
	private final NegocioService negocio;
	private final LavaBusinessProperties configuracion;

	public ModeloGlobal(UsuarioRepository usuarios, NegocioService negocio,
			LavaBusinessProperties configuracion) {
		this.usuarios = usuarios;
		this.negocio = negocio;
		this.configuracion = configuracion;
	}

	@ModelAttribute
	public void agregarDatosGlobales(org.springframework.ui.Model modelo,
			Authentication autenticacion) {
		modelo.addAttribute("negocio", negocio.efectivo());
		modelo.addAttribute("zona", configuracion.zona());
		// Banderas presentes en todos los modelos, aunque no haya sesión.
		modelo.addAttribute("esAdmin", false);
		modelo.addAttribute("esSoporte", false);
		modelo.addAttribute("esOperador", false);
		if (autenticacion != null && autenticacion.getPrincipal() instanceof User usuario) {
			usuarios.porUsername(usuario.getUsername()).ifPresent(actual -> {
				modelo.addAttribute("usuarioActual", actual.nombre());
				modelo.addAttribute("esAdmin", actual.rol() == Rol.ADMINISTRADOR);
				modelo.addAttribute("esSoporte", actual.rol() == Rol.SOPORTE);
				modelo.addAttribute("esOperador", actual.rol() == Rol.OPERADOR);
			});
		}
	}

}
