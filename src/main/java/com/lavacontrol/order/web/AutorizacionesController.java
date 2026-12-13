package com.lavacontrol.order.web;

import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.order.OrdenService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * Cola de autorizaciones de costura (spec §10 y §14, UX §5.6): solo
 * administrador, por la matriz de {@code SecurityConfig} y además validado en
 * {@link OrdenService}. Autorizar firma la línea sin tocar el monto;
 * rechazar exige motivo y la deja pendiente para que la operadora la corrija
 * editando la orden.
 */
@Controller
@RequestMapping("/autorizaciones")
public class AutorizacionesController {

	private static final Map<String, String> AVISOS = Map.of(
			"autorizada", "Costura autorizada.",
			"rechazada", "Costura rechazada; la operadora la corregirá al editar la orden.");

	private final OrdenService ordenes;
	private final UsuarioRepository usuarios;

	public AutorizacionesController(OrdenService ordenes, UsuarioRepository usuarios) {
		this.ordenes = ordenes;
		this.usuarios = usuarios;
	}

	/** La cola, de la línea más antigua a la más reciente (spec §10). */
	@GetMapping
	public String cola(@RequestParam(name = "aviso", required = false) String aviso,
			Authentication autenticacion, Model modelo) {
		modelo.addAttribute("pendientes",
				ordenes.pendientesDeAutorizacion(actor(autenticacion)));
		modelo.addAttribute("aviso", aviso == null ? null : AVISOS.get(aviso));
		return "autorizaciones";
	}

	/** Autoriza la línea (folio + número de línea): la firma con el admin (§10). */
	@PostMapping("/{folio}/{linea}/autorizar")
	public String autorizar(@PathVariable String folio, @PathVariable int linea,
			Authentication autenticacion) {
		ordenes.autorizarCostura(folio, linea, actor(autenticacion));
		return "redirect:/autorizaciones?aviso=autorizada";
	}

	/** Rechaza la línea con motivo: sigue pendiente; el motivo queda en la auditoría. */
	@PostMapping("/{folio}/{linea}/rechazar")
	public String rechazar(@PathVariable String folio, @PathVariable int linea,
			@RequestParam(name = "motivo", required = false) String motivo,
			Authentication autenticacion) {
		ordenes.rechazarCostura(folio, linea, motivo, actor(autenticacion));
		return "redirect:/autorizaciones?aviso=rechazada";
	}

	private Usuario actor(Authentication autenticacion) {
		return usuarios.porUsername(autenticacion.getName())
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
