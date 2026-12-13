package com.lavacontrol.identity.web;

import com.lavacontrol.identity.PoliticaCredenciales;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pantalla de administración de usuarios (spec §14): alta, baja lógica, rol y
 * reset de contraseña. La regla del último administrador responde 409 desde
 * el servicio; el reset y la desactivación invalidan las sesiones del
 * usuario de inmediato.
 */
@Controller
@RequestMapping("/usuarios")
public class UsuarioController {

	private static final Map<String, String> AVISOS = Map.of(
			"creada", "Usuario creado.",
			"desactivada", "Usuario desactivado; sus sesiones se cerraron.",
			"rol", "Rol actualizado.",
			"password", "Contraseña actualizada; el usuario deberá iniciar sesión de nuevo.");

	private final UsuarioService servicio;
	private final UsuarioRepository repositorio;

	public UsuarioController(UsuarioService servicio, UsuarioRepository repositorio) {
		this.servicio = servicio;
		this.repositorio = repositorio;
	}

	@GetMapping
	public String lista(@RequestParam(name = "aviso", required = false) String aviso,
			Model modelo) {
		// `Map.of()` no admite claves nulas: sin `?aviso=` no se consulta.
		pintar(modelo, new FormularioCredenciales(), Map.of(), null,
				aviso == null ? null : AVISOS.get(aviso));
		return "usuarios";
	}

	@PostMapping
	public String crear(@ModelAttribute("form") FormularioCredenciales form,
			Authentication autenticacion, Model modelo) {
		Map<String, String> errores;
		Rol rol = rolDe(form.getRol());
		if (rol == null) {
			errores = erroresDeRol(form);
		}
		else {
			try {
				servicio.crear(form.getUsername(), form.getPassword(), form.getConfirmacion(),
						form.getNombre(), rol, actorId(autenticacion));
				return "redirect:/usuarios?aviso=creada";
			}
			catch (ValidacionException e) {
				errores = e.errores();
			}
			catch (ConflictoException e) {
				errores = Map.of("username", e.getMessage());
			}
		}
		pintar(modelo, form, errores, null, null);
		return "usuarios";
	}

	@PostMapping("/{id}/rol")
	public String cambiarRol(@PathVariable long id, @RequestParam String rol,
			Authentication autenticacion, Model modelo) {
		Rol nuevoRol = rolDe(rol);
		if (nuevoRol == null) {
			pintar(modelo, new FormularioCredenciales(),
					Map.of("rol", "Seleccione un rol válido."), null, null);
			return "usuarios";
		}
		// Un ConflictoException (último administrador) se propaga y responde 409.
		servicio.cambiarRol(id, nuevoRol, actorId(autenticacion));
		return "redirect:/usuarios?aviso=rol";
	}

	@PostMapping("/{id}/reset")
	public String resetearPassword(@PathVariable long id,
			@ModelAttribute("form") FormularioCredenciales form,
			Authentication autenticacion, Model modelo) {
		try {
			servicio.resetearPassword(id, form.getPassword(), form.getConfirmacion(),
					actorId(autenticacion));
			return "redirect:/usuarios?aviso=password";
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCredenciales(), e.errores(), id, null);
			return "usuarios";
		}
	}

	@PostMapping("/{id}/desactivar")
	public String desactivar(@PathVariable long id, Authentication autenticacion) {
		// Un ConflictoException (último administrador) se propaga y responde 409.
		servicio.desactivar(id, actorId(autenticacion));
		return "redirect:/usuarios?aviso=desactivada";
	}

	private void pintar(Model modelo, FormularioCredenciales form, Map<String, String> errores,
			Long resetAbierto, String aviso) {
		java.util.List<Usuario> lista = repositorio.todos();
		// Único administrador activo: en la UI sus acciones quedan bloqueadas
		// y el servidor responde 409 (spec §14.2).
		long adminsActivos = lista.stream()
			.filter(u -> u.rol() == Rol.ADMINISTRADOR && u.activo())
			.count();
		Long ultimoAdmin = (adminsActivos == 1) ? lista.stream()
			.filter(u -> u.rol() == Rol.ADMINISTRADOR && u.activo())
			.findFirst()
			.map(Usuario::id)
			.orElse(null) : null;

		modelo.addAttribute("usuarios", lista);
		modelo.addAttribute("ultimoAdmin", ultimoAdmin);
		modelo.addAttribute("roles", Rol.values());
		modelo.addAttribute("form", form);
		modelo.addAttribute("errores", errores);
		modelo.addAttribute("resetAbierto", resetAbierto);
		modelo.addAttribute("aviso", aviso);
	}

	private static Rol rolDe(String texto) {
		if (texto == null || texto.isBlank()) {
			return null;
		}
		try {
			return Rol.valueOf(texto);
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}

	private static Map<String, String> erroresDeRol(FormularioCredenciales form) {
		LinkedHashMap<String, String> errores = new LinkedHashMap<>();
		errores.put("rol", "Seleccione un rol válido.");
		// Sin rol válido se aplica el mínimo más estricto (8, ADR-054): un rol
		// malformado nunca puede debilitar la regla de la contraseña.
		errores.putAll(PoliticaCredenciales.validar(form.getUsername(), form.getPassword(),
				form.getConfirmacion(), form.getNombre(), null));
		return errores;
	}

	private long actorId(Authentication autenticacion) {
		return repositorio.porUsername(autenticacion.getName())
			.map(Usuario::id)
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
