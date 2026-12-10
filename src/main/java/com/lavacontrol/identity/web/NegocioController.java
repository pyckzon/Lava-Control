package com.lavacontrol.identity.web;

import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioService;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * Edición posterior de la identidad del negocio (ADR-045). Solo el
 * administrador llega aquí; la validación y la auditoría
 * {@code NEGOCIO_EDITADO} viven en {@link NegocioService}. Reutiliza el mismo
 * bloque de campos que la configuración inicial.
 */
@Controller
public class NegocioController {

	private static final Map<String, String> AVISOS = Map.of(
			"editado", "Datos del negocio actualizados.");

	private final NegocioService negocio;
	private final UsuarioRepository repositorio;

	public NegocioController(NegocioService negocio, UsuarioRepository repositorio) {
		this.negocio = negocio;
		this.repositorio = repositorio;
	}

	@GetMapping("/negocio")
	public String formulario(@RequestParam(name = "aviso", required = false) String aviso,
			Model modelo) {
		DatosNegocio datos = negocio.efectivo();
		modelo.addAttribute("form",
				new FormularioSetup(datos.nombre(), datos.direccion(), datos.telefono(),
						datos.lema()));
		modelo.addAttribute("errores", Map.of());
		// `Map.of()` no admite claves nulas: sin `?aviso=` no se consulta.
		modelo.addAttribute("aviso", aviso == null ? null : AVISOS.get(aviso));
		return "negocio";
	}

	@PostMapping("/negocio")
	public String guardar(@ModelAttribute("form") FormularioSetup form,
			Authentication autenticacion, Model modelo) {
		try {
			negocio.actualizar(
					new DatosNegocio(form.getNombreNegocio(), form.getDireccion(),
							form.getTelefono(), form.getLema()),
					actorId(autenticacion));
		}
		catch (ValidacionException e) {
			modelo.addAttribute("errores", e.errores());
			modelo.addAttribute("aviso", null);
			return "negocio";
		}
		return "redirect:/negocio?aviso=editado";
	}

	private long actorId(Authentication autenticacion) {
		return repositorio.porUsername(autenticacion.getName())
			.map(Usuario::id)
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
