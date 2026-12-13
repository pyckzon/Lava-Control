package com.lavacontrol.identity.web;

import com.lavacontrol.identity.ConfiguracionInicialService;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.Map;

/**
 * Configuración inicial, una sola vez (spec §6 y §14, ADR-035, ADR-045 y
 * ADR-054): captura la identidad del negocio y crea el primer administrador.
 *
 * <ul>
 *   <li>{@code GET /setup}: formulario solo si aún no hay usuarios; si ya
 *       existe alguno responde 404. El usuario se precarga como {@code admin}
 *       y la pantalla deja claro que <strong>no existe ninguna cuenta</strong>
 *       hasta completar este formulario.</li>
 *   <li>{@code POST /setup}: 404 si ya hay usuarios; la carrera dentro de la
 *       transacción la pierde la otra petición con 409. Si la validación de
 *       cualquiera de los dos bloques falla, se pintan todos los errores en
 *       el mismo formulario y no se escribe nada.</li>
 * </ul>
 */
@Controller
public class SetupController {

	/** Sugerencia precargada en el formulario; no es una cuenta existente. */
	static final String USUARIO_PRECARGADO = "admin";

	private final ConfiguracionInicialService configuracion;

	public SetupController(ConfiguracionInicialService configuracion) {
		this.configuracion = configuracion;
	}

	@GetMapping("/setup")
	public String formulario(Model modelo) {
		configuracion.exigirSinUsuarios();
		FormularioSetup form = new FormularioSetup();
		// Precarga sugerida, no una cuenta creada: hasta que no se envíe este
		// formulario no existe ningún usuario (ADR-054).
		form.setUsername(USUARIO_PRECARGADO);
		modelo.addAttribute("form", form);
		modelo.addAttribute("errores", Map.of());
		return "setup";
	}

	@PostMapping("/setup")
	public String crear(@ModelAttribute("form") FormularioSetup form, Model modelo) {
		try {
			configuracion.configurar(
					new DatosNegocio(form.getNombreNegocio(), form.getDireccion(),
							form.getTelefono(), form.getLema()),
					form.getUsername(), form.getPassword(), form.getConfirmacion(),
					form.getNombre());
		}
		catch (ValidacionException e) {
			modelo.addAttribute("errores", e.errores());
			return "setup";
		}
		return "redirect:/login?setup=ok";
	}

}
