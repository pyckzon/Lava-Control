package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.TramoService;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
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

import java.util.Map;

/**
 * Pantalla de administración del catálogo (ADR-046, spec §5.4). Solo el
 * administrador: la ruta está en la matriz de {@code SecurityConfig} y el
 * servicio vuelve a exigir el rol.
 *
 * <p>El alta puede dejar un <strong>borrador</strong> (servicio sin precio): se
 * guarda, se ve en la tabla y no aparece en la captura de la orden hasta que se
 * le agregue una variante con precio. Nada se borra: todo se desactiva.</p>
 */
@Controller
@RequestMapping("/catalogo")
public class CatalogoController {

	private static final Map<String, String> AVISOS = Map.of(
			"servicio", "Servicio creado.",
			"editado", "Servicio actualizado.",
			"variante", "Variante guardada.",
			"estado", "Estado actualizado.",
			"tramos", "Tramos guardados.");

	private final CatalogoService servicio;
	private final TramoService tramos;
	private final UsuarioRepository usuarios;

	public CatalogoController(CatalogoService servicio, TramoService tramos,
			UsuarioRepository usuarios) {
		this.servicio = servicio;
		this.tramos = tramos;
		this.usuarios = usuarios;
	}

	@GetMapping
	public String catalogo(@RequestParam(name = "aviso", required = false) String aviso,
			Model modelo) {
		// `Map.of()` no admite claves nulas: sin `?aviso=` no se consulta.
		pintar(modelo, new FormularioCatalogo(), null, Map.of(),
				aviso == null ? null : AVISOS.get(aviso));
		return "catalogo";
	}

	@PostMapping
	public String crear(@ModelAttribute("form") FormularioCatalogo form,
			Authentication autenticacion, Model modelo) {
		try {
			servicio.crear(form.aAlta(), actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, form, null, e.errores(), null);
			return "catalogo";
		}
		catch (ConflictoException e) {
			pintar(modelo, form, null, Map.of("nombre", e.getMessage()), null);
			return "catalogo";
		}
		return "redirect:/catalogo?aviso=servicio";
	}

	@PostMapping("/{id}")
	public String editar(@PathVariable long id,
			@RequestParam(name = "nombre", required = false) String nombre,
			@RequestParam(name = "minimoGramos", required = false) String minimoGramos,
			@RequestParam(name = "minimoCentavos", required = false) String minimoCentavos,
			Authentication autenticacion, Model modelo) {
		try {
			servicio.editar(id, nombre, minimoGramos, minimoCentavos, actor(autenticacion));
		}
		catch (ValidacionException e) {
			// Lo capturado va a `edicion` y no al alta: si se pintara en el
			// formulario de "Nuevo servicio", un segundo clic crearía un
			// servicio duplicado.
			pintar(modelo, new FormularioCatalogo(),
					formularioEditado(id, nombre, minimoGramos, minimoCentavos), e.errores(),
					null);
			return "catalogo";
		}
		return "redirect:/catalogo?aviso=editado";
	}

	@PostMapping("/{id}/activar")
	public String activar(@PathVariable long id, Authentication autenticacion, Model modelo,
			jakarta.servlet.http.HttpServletResponse respuesta) {
		try {
			servicio.activar(id, actor(autenticacion));
		}
		catch (ValidacionException e) {
			// Spec §5.4: activar un borrador sin precio responde 422 con el motivo.
			respuesta.setStatus(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY.value());
			pintar(modelo, new FormularioCatalogo(), null, e.errores(), null);
			return "catalogo";
		}
		return "redirect:/catalogo?aviso=estado";
	}

	@PostMapping("/{id}/desactivar")
	public String desactivar(@PathVariable long id, Authentication autenticacion) {
		servicio.desactivar(id, actor(autenticacion));
		return "redirect:/catalogo?aviso=estado";
	}

	@PostMapping("/{id}/variantes")
	public String agregarVariante(@PathVariable long id,
			@RequestParam(name = "varianteNombre", required = false) String nombre,
			@RequestParam(name = "variantePrecio", required = false) String precio,
			@RequestParam(name = "varianteComision", required = false) String comision,
			Authentication autenticacion, Model modelo) {
		try {
			servicio.agregarVariante(id, nombre, precio, comision, actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVarianteNueva(id, nombre, precio, comision), e.errores(), null);
			return "catalogo";
		}
		catch (ConflictoException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVarianteNueva(id, nombre, precio, comision),
					Map.of("varianteNombre", e.getMessage()), null);
			return "catalogo";
		}
		return "redirect:/catalogo?aviso=variante";
	}

	@PostMapping("/variantes/{id}")
	public String editarVariante(@PathVariable long id,
			@RequestParam(name = "varianteNombre", required = false) String nombre,
			@RequestParam(name = "variantePrecio", required = false) String precio,
			@RequestParam(name = "varianteComision", required = false) String comision,
			Authentication autenticacion, Model modelo) {
		try {
			servicio.editarVariante(id, nombre, precio, comision, actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVariante(null, id, nombre, precio, comision), e.errores(), null);
			return "catalogo";
		}
		catch (ConflictoException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVariante(null, id, nombre, precio, comision),
					Map.of("varianteNombre", e.getMessage()), null);
			return "catalogo";
		}
		return "redirect:/catalogo?aviso=variante";
	}

	@PostMapping("/variantes/{id}/activar")
	public String activarVariante(@PathVariable long id, Authentication autenticacion) {
		servicio.activarVariante(id, actor(autenticacion));
		return "redirect:/catalogo?aviso=estado";
	}

	@PostMapping("/variantes/{id}/desactivar")
	public String desactivarVariante(@PathVariable long id, Authentication autenticacion) {
		servicio.desactivarVariante(id, actor(autenticacion));
		return "redirect:/catalogo?aviso=estado";
	}

	/**
	 * Guardado de la tabla de tramos de un servicio (ADR-049). Solo el
	 * administrador: la ruta está en la matriz de {@code SecurityConfig} y
	 * {@link TramoService} vuelve a exigir el rol. Si la tabla no cierra no se
	 * escribe nada y se repinta con lo capturado.
	 */
	@PostMapping("/{id}/tramos")
	public String guardarTramos(@PathVariable long id,
			@ModelAttribute("tramos") FormularioTramos form,
			Authentication autenticacion, Model modelo) {
		try {
			tramos.guardar(id, form.getPrecios(), actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCatalogo(), null, e.errores(), null,
					FormularioTramos.capturado(id, form.getPrecios()));
			return "catalogo";
		}
		return "redirect:/catalogo?aviso=tramos";
	}

	/** El formulario de edición repintado con lo que el administrador envió. */
	private static FormularioCatalogo formularioEditado(long servicioId, String nombre,
			String minimoGramos, String minimoCentavos) {
		FormularioCatalogo form = new FormularioCatalogo();
		form.setServicioId(servicioId);
		form.setNombre(nombre);
		form.setMinimoGramos(minimoGramos);
		form.setMinimoCentavos(minimoCentavos);
		return form;
	}

	/** El formulario repintado con la variante que el administrador envió. */
	private static FormularioCatalogo formularioDeVariante(Long servicioId, Long varianteId,
			String nombre, String precio, String comision) {
		FormularioCatalogo form = new FormularioCatalogo();
		form.setServicioId(servicioId);
		form.setVarianteId(varianteId);
		form.setVarianteNombre(nombre);
		form.setVariantePrecio(precio);
		form.setVarianteComision(comision);
		return form;
	}

	/**
	 * El formulario repintado cuando falló el alta de una variante nueva: sin
	 * identificador de variante, pero marcado como tal para que «Corregir»
	 * apunte a {@code /catalogo/{servicioId}/variantes} y no a la edición del
	 * servicio.
	 */
	private static FormularioCatalogo formularioDeVarianteNueva(long servicioId, String nombre,
			String precio, String comision) {
		FormularioCatalogo form = formularioDeVariante(servicioId, null, nombre, precio, comision);
		form.setVarianteNueva(true);
		return form;
	}

	private void pintar(Model modelo, FormularioCatalogo form, FormularioCatalogo edicion,
			Map<String, String> errores, String aviso) {
		pintar(modelo, form, edicion, errores, aviso, null);
	}

	private void pintar(Model modelo, FormularioCatalogo form, FormularioCatalogo edicion,
			Map<String, String> errores, String aviso, FormularioTramos tramos) {
		modelo.addAttribute("servicios", servicio.todos());
		modelo.addAttribute("tipos", TipoCalculo.values());
		modelo.addAttribute("form", form);
		modelo.addAttribute("edicion", edicion);
		modelo.addAttribute("errores", errores);
		modelo.addAttribute("aviso", aviso);
		// Con tramos capturados, la tarjeta repinta esos valores en vez de los
		// de la base; sin captura (nulo) manda lo guardado.
		modelo.addAttribute("tramos", tramos);
	}

	private Usuario actor(Authentication autenticacion) {
		return usuarios.porUsername(autenticacion.getName())
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
