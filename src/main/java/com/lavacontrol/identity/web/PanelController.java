package com.lavacontrol.identity.web;

import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioService;
import com.lavacontrol.order.OrdenService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.format.DateTimeFormatter;

/**
 * Panel del día (spec §14, Tanda B): fecha de negocio, identidad, accesos
 * rápidos y conteos con alertas —órdenes de hoy por estado y pendientes de
 * trabajo (costuras, secados por pesar, tickets fallidos o desactualizados)—.
 *
 * <p>La fecha es la del negocio según el reloj inyectado de
 * {@link OrdenService#hoy()}; la identidad sale de
 * {@link NegocioService#efectivo()} (ADR-045).</p>
 */
@Controller
public class PanelController {

	private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final NegocioService negocio;
	private final OrdenService ordenes;
	private final UsuarioRepository usuarios;

	public PanelController(NegocioService negocio, OrdenService ordenes,
			UsuarioRepository usuarios) {
		this.negocio = negocio;
		this.ordenes = ordenes;
		this.usuarios = usuarios;
	}

	@GetMapping("/")
	public String panel(Authentication autenticacion, Model modelo) {
		DatosNegocio datos = negocio.efectivo();
		Usuario actor = autenticacion != null
				&& autenticacion.getPrincipal() instanceof User usuario
				? usuarios.porUsername(usuario.getUsername()).orElse(null) : null;
		modelo.addAttribute("fecha", ordenes.hoy().format(FORMATO_FECHA));
		modelo.addAttribute("hoyIso", ordenes.hoy().toString());
		modelo.addAttribute("negocioActual", datos);
		modelo.addAttribute("conteos", actor == null ? null : ordenes.conteosPanel(actor));
		return "panel";
	}

}
