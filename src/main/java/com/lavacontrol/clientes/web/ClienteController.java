package com.lavacontrol.clientes.web;

import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.clientes.TelefonoDuplicadoException;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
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

import java.util.List;
import java.util.Map;

/**
 * Pantalla y endpoint de clientes (ADR-047, spec §5.5). Operador y
 * Administrador; Soporte queda fuera por la matriz de {@code SecurityConfig} y
 * el servicio vuelve a comprobarlo.
 *
 * <p>Los endpoints {@code /clientes/buscar}, {@code /clientes/{id}/seleccion},
 * {@code GET /clientes/rapido} y {@code POST /clientes/rapido} devuelven
 * fragmentos para que la captura de la orden busque, muestre y dé de alta al
 * cliente <strong>sin salir de la nota</strong>: la pantalla de órdenes
 * incluye {@code fragments/cliente :: buscador} y {@code :: seleccionado}, y
 * abre el alta rápida con HTMX.</p>
 */
@Controller
@RequestMapping("/clientes")
public class ClienteController {

	private static final Map<String, String> AVISOS = Map.of(
			"creado", "Cliente creado.",
			"editado", "Cliente actualizado.",
			"desactivado", "Cliente desactivado; ya no aparece en la búsqueda.");

	private final ClienteService servicio;
	private final UsuarioRepository usuarios;

	public ClienteController(ClienteService servicio, UsuarioRepository usuarios) {
		this.servicio = servicio;
		this.usuarios = usuarios;
	}

	// ------------------------------------------------------------- pantallas

	@GetMapping
	public String lista(@RequestParam(name = "q", required = false) String consulta,
			@RequestParam(name = "aviso", required = false) String aviso, Model modelo) {
		modelo.addAttribute("clientes", servicio.buscar(consulta));
		modelo.addAttribute("consulta", consulta == null ? "" : consulta);
		modelo.addAttribute("form", new FormularioCliente());
		modelo.addAttribute("errores", Map.of());
		modelo.addAttribute("coincidencias", List.of());
		modelo.addAttribute("pendiente", false);
		// `Map.of()` no admite claves nulas: sin `?aviso=` no se consulta.
		modelo.addAttribute("aviso", aviso == null ? null : AVISOS.get(aviso));
		return "clientes";
	}

	@GetMapping("/{id}")
	public String ficha(@PathVariable long id,
			@RequestParam(name = "aviso", required = false) String aviso, Model modelo) {
		Cliente cliente = servicio.porId(id);
		modelo.addAttribute("cliente", cliente);
		modelo.addAttribute("form", new FormularioCliente(cliente));
		modelo.addAttribute("errores", Map.of());
		// La plantilla los consulta siempre: sin aviso no hay coincidencias.
		modelo.addAttribute("coincidencias", List.of());
		modelo.addAttribute("pendiente", false);
		modelo.addAttribute("aviso", aviso == null ? null : AVISOS.get(aviso));
		return "cliente";
	}

	@PostMapping
	public String crear(@ModelAttribute("form") FormularioCliente form,
			Authentication autenticacion, Model modelo) {
		try {
			long id = servicio.crear(form.getNombre(), form.getTelefono(), form.getDireccion(),
					form.getNotas(), form.isConfirmar(), actor(autenticacion));
			return "redirect:/clientes/" + id + "?aviso=creado";
		}
		catch (ValidacionException e) {
			pintarLista(modelo, form, e.errores(), List.of(), false, null);
			return "clientes";
		}
		catch (TelefonoDuplicadoException e) {
			pintarLista(modelo, form, Map.of(), e.coincidencias(), true, null);
			return "clientes";
		}
	}

	@PostMapping("/{id}/editar")
	public String editar(@PathVariable long id, @ModelAttribute("form") FormularioCliente form,
			Authentication autenticacion, Model modelo) {
		try {
			servicio.editar(id, form.getNombre(), form.getTelefono(), form.getDireccion(),
					form.getNotas(), form.isConfirmar(), actor(autenticacion));
		}
		catch (ValidacionException e) {
			modelo.addAttribute("cliente", servicio.porId(id));
			modelo.addAttribute("form", form);
			modelo.addAttribute("errores", e.errores());
			modelo.addAttribute("coincidencias", List.of());
			modelo.addAttribute("pendiente", false);
			modelo.addAttribute("aviso", null);
			return "cliente";
		}
		catch (TelefonoDuplicadoException e) {
			// Mismo aviso que el alta: el teléfono de otra persona no bloquea,
			// se pide confirmación explícita (ADR-047).
			modelo.addAttribute("cliente", servicio.porId(id));
			modelo.addAttribute("form", form);
			modelo.addAttribute("errores", Map.of());
			modelo.addAttribute("coincidencias", e.coincidencias());
			modelo.addAttribute("pendiente", true);
			modelo.addAttribute("aviso", null);
			return "cliente";
		}
		return "redirect:/clientes/" + id + "?aviso=editado";
	}

	@PostMapping("/{id}/desactivar")
	public String desactivar(@PathVariable long id, Authentication autenticacion) {
		servicio.desactivar(id, actor(autenticacion));
		return "redirect:/clientes?aviso=desactivado";
	}

	// -------------------------------------------- fragmentos para la orden

	/** Resultados de la búsqueda, sin recargar la página (HTMX). */
	@GetMapping("/buscar")
	public String buscar(@RequestParam(name = "q", required = false) String consulta,
			Model modelo) {
		modelo.addAttribute("clientes", servicio.buscar(consulta));
		return "fragments/cliente :: resultados";
	}

	/** El cliente elegido, como bloque para la nota. */
	@GetMapping("/{id}/seleccion")
	public String seleccionar(@PathVariable long id, Model modelo) {
		modelo.addAttribute("cliente", servicio.porId(id));
		return "fragments/cliente :: seleccionado";
	}

	/**
	 * Alta rápida dentro de la nota: devuelve el formulario vacío para que la
	 * pantalla de órdenes lo abra con HTMX sin recargar (ADR-047).
	 */
	@GetMapping("/rapido")
	public String rapido(Model modelo) {
		modelo.addAttribute("form", new FormularioCliente());
		modelo.addAttribute("errores", Map.of());
		return "fragments/cliente :: rapido";
	}

	/**
	 * Alta rápida desde la captura de la orden: guarda el cliente en su propia
	 * transacción y devuelve el bloque seleccionado. Si el teléfono ya existe,
	 * devuelve las coincidencias para decidir sin salir de la nota.
	 */
	@PostMapping("/rapido")
	public String rapido(@ModelAttribute("form") FormularioCliente form,
			Authentication autenticacion, Model modelo) {
		try {
			Cliente creado = servicio.porId(servicio.crear(form.getNombre(),
					form.getTelefono(), form.getDireccion(), form.getNotas(),
					form.isConfirmar(), actor(autenticacion)));
			modelo.addAttribute("cliente", creado);
			return "fragments/cliente :: rapidoOk";
		}
		catch (ValidacionException e) {
			modelo.addAttribute("form", form);
			modelo.addAttribute("errores", e.errores());
			return "fragments/cliente :: rapido";
		}
		catch (TelefonoDuplicadoException e) {
			modelo.addAttribute("form", form);
			modelo.addAttribute("coincidencias", e.coincidencias());
			return "fragments/cliente :: rapidoCoincidencias";
		}
	}

	private void pintarLista(Model modelo, FormularioCliente form, Map<String, String> errores,
			List<Cliente> coincidencias, boolean pendiente, String aviso) {
		modelo.addAttribute("clientes", servicio.listar());
		modelo.addAttribute("consulta", "");
		modelo.addAttribute("form", form);
		modelo.addAttribute("errores", errores);
		modelo.addAttribute("coincidencias", coincidencias);
		modelo.addAttribute("pendiente", pendiente);
		modelo.addAttribute("aviso", aviso);
	}

	private Usuario actor(Authentication autenticacion) {
		return usuarios.porUsername(autenticacion.getName())
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
