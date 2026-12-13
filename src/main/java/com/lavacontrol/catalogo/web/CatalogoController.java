package com.lavacontrol.catalogo.web;

import com.lavacontrol.catalogo.AltaServicio;
import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.TramoService;
import com.lavacontrol.catalogo.VarianteServicio;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pantalla de administración del catálogo (ADR-046, spec §5.4). Solo el
 * administrador: la ruta está en la matriz de {@code SecurityConfig} y el
 * servicio vuelve a exigir el rol.
 *
 * <p>Esta capa es la dueña de la <strong>captura en pesos y kilos</strong>
 * (reporte UX): convierte con {@link CapturaPesos} antes de llamar al
 * servicio y reexpresa en pesos los mensajes de rango que el servicio emite
 * en centavos. Ni las reglas ni los rangos ni las claves de error cambian.</p>
 *
 * <p>El alta puede dejar un servicio <strong>sin terminar</strong> (sin
 * precio): se guarda, se ve en la lista y no aparece en la captura de la
 * orden hasta que se le agregue un precio. Nada se borra: todo se
 * desactiva.</p>
 */
@Controller
@RequestMapping("/catalogo")
public class CatalogoController {

	/** Ayuda de cada tipo de cálculo, en lenguaje del dueño (reporte UX). */
	private static final Map<String, String> AYUDAS = Map.of(
			"POR_KG", "Se cobra según el peso. Ejemplo: Lavado, $20.00 por kilo.",
			"POR_TAMANO", "Se cobra según el tamaño. Ejemplo: Edredón kingsize, $120.00.",
			"POR_PIEZA", "Se cobra por prenda. Ejemplo: Tenis, $100.00 por pieza.",
			"POR_PIEZA_GRANDE",
			"Se cobra por prenda; use este tipo para las prendas grandes. "
					+ "Ejemplo: Chamarra, $100.00 por pieza.",
			"PRECIO_VARIABLE",
			"La cajera escribe el precio en cada orden y usted lo autoriza. Ejemplo: Costura.",
			"POR_ARTICULO",
			"Aún no está disponible: cree cada artículo de tintorería como «Por pieza».",
			"DOMICILIO_KM",
			"Aún no está disponible: se habilitará cuando exista la calculadora de domicilio.");

	private final CatalogoService servicio;
	private final TramoService tramos;
	private final UsuarioRepository usuarios;

	/** La captura en pesos/kilos y el dominio en enteros viven juntos aquí. */
	private static final CapturaPesos captura = CapturaPesos.INSTANCIA;

	public CatalogoController(CatalogoService servicio, TramoService tramos,
			UsuarioRepository usuarios) {
		this.servicio = servicio;
		this.tramos = tramos;
		this.usuarios = usuarios;
	}

	@GetMapping
	public String catalogo(@RequestParam(name = "aviso", required = false) String aviso,
			@RequestParam(name = "objeto", required = false) String objeto, Model modelo) {
		// `Map.of()` no admite claves nulas: sin `?aviso=` no se consulta.
		pintar(modelo, new FormularioCatalogo(), null, Map.of(),
				mensajeDeAviso(aviso, objeto), null);
		return "catalogo";
	}

	@PostMapping
	public String crear(@ModelAttribute("form") FormularioCatalogo form,
			Authentication autenticacion, RedirectAttributes redireccion, Model modelo,
			jakarta.servlet.http.HttpServletResponse respuesta) {
		Map<String, String> errores = new LinkedHashMap<>();
		String minimoGramos = captura.aGramos(form.getPesoMinimo(), "minimoGramos", errores);
		String minimoCentavos = captura.aCentavosMonto(form.getMontoMinimo(), "minimoCentavos",
				errores);
		String precio = captura.aCentavosPrecio(form.getVariantePrecio(), "variantePrecio",
				errores);
		String comision = captura.aCentavosMonto(form.getVarianteComision(), "varianteComision",
				errores);
		if (!errores.isEmpty()) {
			// Nada se guarda: el error queda junto al campo capturado y la
			// respuesta dice que el dato no se pudo procesar (revisión M4).
			respuesta.setStatus(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY.value());
			pintar(modelo, form, null, errores, null, null);
			return "catalogo";
		}
		try {
			// La fila de precio es opcional: si no se capturó ningún monto, la
			// sugerencia «Único» del formulario no se envía y el servicio queda
			// sin terminar (ADR-046), igual que si el campo viniera vacío.
			String varianteNombre = precio.isEmpty() && comision.isEmpty() ? ""
					: form.getVarianteNombre();
			servicio.crear(new AltaServicio(form.getNombre(), form.getTipo(), minimoGramos,
					minimoCentavos, varianteNombre, precio, comision),
					actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, form, null, captura.enPesos(e.errores()), null, null);
			return "catalogo";
		}
		catch (ConflictoException e) {
			pintar(modelo, form, null, Map.of("nombre", e.getMessage()), null, null);
			return "catalogo";
		}
		return conAviso(redireccion, "servicio", recortar(form.getNombre()));
	}

	@PostMapping("/{id}")
	public String editar(@PathVariable long id,
			@RequestParam(name = "nombre", required = false) String nombre,
			@RequestParam(name = "pesoMinimo", required = false) String pesoMinimo,
			@RequestParam(name = "montoMinimo", required = false) String montoMinimo,
			Authentication autenticacion, RedirectAttributes redireccion, Model modelo) {
		// El bloque «Otras reglas» se deshabilita desde el JS para los tipos
		// que no son por kilo (revisión M2): el campo ausente equivale a 0.
		// Un vacío explícito sí sigue siendo error del dominio.
		String pesoCapturado = pesoMinimo == null ? "0" : pesoMinimo;
		Map<String, String> errores = new LinkedHashMap<>();
		String minimoGramos = captura.aGramos(pesoCapturado, "minimoGramos", errores);
		String minimoCentavos = captura.aCentavosMonto(montoMinimo, "minimoCentavos", errores);
		if (!errores.isEmpty()) {
			pintar(modelo, new FormularioCatalogo(),
					formularioEditado(id, nombre, pesoCapturado, montoMinimo), errores, null,
					null);
			return "catalogo";
		}
		try {
			servicio.editar(id, nombre, minimoGramos, minimoCentavos, actor(autenticacion));
		}
		catch (ValidacionException e) {
			// Lo capturado va a la tarjeta de revisión y no al alta: si se
			// pintara en "Nuevo servicio", un segundo clic crearía un duplicado.
			pintar(modelo, new FormularioCatalogo(),
					formularioEditado(id, nombre, pesoCapturado, montoMinimo),
					captura.enPesos(e.errores()), null, null);
			return "catalogo";
		}
		return conAviso(redireccion, "editado", recortar(nombre));
	}

	@PostMapping("/{id}/activar")
	public String activar(@PathVariable long id, Authentication autenticacion,
			RedirectAttributes redireccion, Model modelo,
			jakarta.servlet.http.HttpServletResponse respuesta) {
		try {
			servicio.activar(id, actor(autenticacion));
		}
		catch (ValidacionException e) {
			// Spec §5.4: activar un servicio sin precio responde 422 con el motivo.
			respuesta.setStatus(org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY.value());
			// Esta pantalla no tiene ningún campo que marcar: el motivo se
			// pinta como aviso de error con el nombre del servicio y sin el
			// resumen genérico de «campos marcados» (revisión L6).
			String motivo = captura.enPesos(e.errores()).values()
				.stream()
				.findFirst()
				.orElse(CatalogoService.MOTIVO_SIN_PRECIO + ".");
			pintar(modelo, new FormularioCatalogo(), null, Map.of(), null, null);
			modelo.addAttribute("error", "No se puede activar \""
					+ nombreDeServicio(id) + "\": " + enMinuscula(motivo));
			return "catalogo";
		}
		return conAviso(redireccion, "estado", nombreDeServicio(id));
	}

	@PostMapping("/{id}/desactivar")
	public String desactivar(@PathVariable long id, Authentication autenticacion,
			RedirectAttributes redireccion) {
		servicio.desactivar(id, actor(autenticacion));
		return conAviso(redireccion, "estado", nombreDeServicio(id));
	}

	@PostMapping("/{id}/variantes")
	public String agregarVariante(@PathVariable long id,
			@RequestParam(name = "varianteNombre", required = false) String nombre,
			@RequestParam(name = "variantePrecio", required = false) String precioCapturado,
			@RequestParam(name = "varianteComision", required = false) String comisionCapturada,
			Authentication autenticacion, RedirectAttributes redireccion, Model modelo) {
		Map<String, String> errores = new LinkedHashMap<>();
		String precio = captura.aCentavosPrecio(precioCapturado, "variantePrecio", errores);
		String comision = captura.aCentavosMonto(comisionCapturada, "varianteComision", errores);
		if (!errores.isEmpty()) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVarianteNueva(id, nombre, precioCapturado, comisionCapturada),
					errores, null, null);
			return "catalogo";
		}
		try {
			servicio.agregarVariante(id, nombre, precio, comision, actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVarianteNueva(id, nombre, precioCapturado, comisionCapturada),
					captura.enPesos(e.errores()), null, null);
			return "catalogo";
		}
		catch (ConflictoException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVarianteNueva(id, nombre, precioCapturado, comisionCapturada),
					Map.of("varianteNombre", e.getMessage()), null, null);
			return "catalogo";
		}
		return conAviso(redireccion, "variante", recortar(nombre));
	}

	@PostMapping("/variantes/{id}")
	public String editarVariante(@PathVariable long id,
			@RequestParam(name = "varianteNombre", required = false) String nombre,
			@RequestParam(name = "variantePrecio", required = false) String precioCapturado,
			@RequestParam(name = "varianteComision", required = false) String comisionCapturada,
			Authentication autenticacion, RedirectAttributes redireccion, Model modelo) {
		Map<String, String> errores = new LinkedHashMap<>();
		String precio = captura.aCentavosPrecio(precioCapturado, "variantePrecio", errores);
		String comision = captura.aCentavosMonto(comisionCapturada, "varianteComision", errores);
		if (!errores.isEmpty()) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVariante(null, id, nombre, precioCapturado, comisionCapturada),
					errores, null, null);
			return "catalogo";
		}
		try {
			servicio.editarVariante(id, nombre, precio, comision, actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVariante(null, id, nombre, precioCapturado, comisionCapturada),
					captura.enPesos(e.errores()), null, null);
			return "catalogo";
		}
		catch (ConflictoException e) {
			pintar(modelo, new FormularioCatalogo(),
					formularioDeVariante(null, id, nombre, precioCapturado, comisionCapturada),
					Map.of("varianteNombre", e.getMessage()), null, null);
			return "catalogo";
		}
		return conAviso(redireccion, "variante", recortar(nombre));
	}

	@PostMapping("/variantes/{id}/activar")
	public String activarVariante(@PathVariable long id, Authentication autenticacion,
			RedirectAttributes redireccion) {
		servicio.activarVariante(id, actor(autenticacion));
		return conAviso(redireccion, "estado", nombreDeVariante(id));
	}

	@PostMapping("/variantes/{id}/desactivar")
	public String desactivarVariante(@PathVariable long id, Authentication autenticacion,
			RedirectAttributes redireccion) {
		servicio.desactivarVariante(id, actor(autenticacion));
		return conAviso(redireccion, "estado", nombreDeVariante(id));
	}

	/**
	 * Guardado de la tabla de tramos de un servicio (ADR-049). Solo el
	 * administrador: la ruta está en la matriz de {@code SecurityConfig} y
	 * {@link TramoService} vuelve a exigir el rol. La captura llega en pesos y
	 * la tabla entera se guarda de una vez: si algo no cierra, no se escribe
	 * nada y se repinta lo capturado.
	 */
	@PostMapping("/{id}/tramos")
	public String guardarTramos(@PathVariable long id,
			@ModelAttribute("tramos") FormularioTramos form,
			Authentication autenticacion, RedirectAttributes redireccion, Model modelo) {
		List<String> capturados = form.getPrecios();
		Map<String, String> errores = new LinkedHashMap<>();
		List<String> centavos = new ArrayList<>(capturados.size());
		for (int i = 0; i < capturados.size(); i++) {
			centavos.add(captura.aCentavosPrecio(capturados.get(i), "precios[" + i + "]",
					errores));
		}
		if (!errores.isEmpty()) {
			pintar(modelo, new FormularioCatalogo(), null, errores, null,
					FormularioTramos.capturado(id, capturados));
			return "catalogo";
		}
		try {
			tramos.guardar(id, centavos, actor(autenticacion));
		}
		catch (ValidacionException e) {
			pintar(modelo, new FormularioCatalogo(), null, captura.enPesos(e.errores()), null,
					FormularioTramos.capturado(id, capturados));
			return "catalogo";
		}
		return conAviso(redireccion, "tramos", nombreDeServicio(id));
	}

	// --------------------------------------------------------------- apoyo

	/**
	 * Aviso de éxito con el nombre del objeto guardado, p. ej.
	 * «Servicio "Planchado" guardado.». El nombre viaja en la query string ya
	 * codificado por Spring y se pinta escapado.
	 */
	private static String mensajeDeAviso(String clave, String objeto) {
		String nombre = recortar(objeto);
		if (nombre.isEmpty()) {
			return clave == null ? null : "Cambios guardados.";
		}
		return switch (clave == null ? "" : clave) {
			case "servicio", "editado" -> "Servicio \"" + nombre + "\" guardado.";
			case "variante" -> "Precio de \"" + nombre + "\" guardado.";
			case "tramos" -> "Precios por cantidad de \"" + nombre + "\" guardados.";
			case "estado" -> "Estado de \"" + nombre + "\" actualizado.";
			default -> null;
		};
	}

	private static String conAviso(RedirectAttributes redireccion, String clave, String objeto) {
		redireccion.addAttribute("aviso", clave);
		redireccion.addAttribute("objeto", objeto);
		return "redirect:/catalogo";
	}

	/** El formulario de edición repintado con lo que el administrador envió. */
	private static FormularioCatalogo formularioEditado(long servicioId, String nombre,
			String pesoMinimo, String montoMinimo) {
		FormularioCatalogo form = new FormularioCatalogo();
		form.setServicioId(servicioId);
		form.setNombre(nombre);
		form.setPesoMinimo(pesoMinimo);
		form.setMontoMinimo(montoMinimo);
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
	 * identificador de variante, pero marcado como tal para que la tarjeta de
	 * revisión apunte a {@code /catalogo/{servicioId}/variantes} y no a la
	 * edición del servicio.
	 */
	private static FormularioCatalogo formularioDeVarianteNueva(long servicioId, String nombre,
			String precio, String comision) {
		FormularioCatalogo form = formularioDeVariante(servicioId, null, nombre, precio, comision);
		form.setVarianteNueva(true);
		return form;
	}

	/**
	 * Título de la tarjeta de revisión, con el objeto: «Revisa el precio de
	 * "Grande" (Planchado)» o «Revisa el servicio "Planchado"».
	 */
	private String tituloDeEdicion(FormularioCatalogo edicion) {
		if (edicion == null) {
			return null;
		}
		if (edicion.isVarianteExistente() || edicion.isVarianteNueva()) {
			String servicioNombre = nombreDelServicioDe(edicion);
			String variante = recortar(edicion.getVarianteNombre());
			if (variante.isEmpty() && edicion.getVarianteId() != null) {
				variante = nombreDeVariante(edicion.getVarianteId());
			}
			return variante.isEmpty()
					? "Revisa el precio de una variante de \"" + servicioNombre + "\""
					: "Revisa el precio de \"" + variante + "\" (" + servicioNombre + ")";
		}
		String nombre = recortar(edicion.getNombre());
		if (nombre.isEmpty()) {
			nombre = nombreDeServicio(edicion.getServicioId());
		}
		return "Revisa el servicio \"" + nombre + "\"";
	}

	private String nombreDelServicioDe(FormularioCatalogo edicion) {
		if (edicion.getServicioId() != null) {
			return nombreDeServicio(edicion.getServicioId());
		}
		if (edicion.getVarianteId() != null) {
			return servicio.todos().stream()
				.filter(s -> s.variantes().stream()
					.anyMatch(v -> v.id() == edicion.getVarianteId()))
				.map(Servicio::nombre)
				.findFirst()
				.orElse("este servicio");
		}
		return "este servicio";
	}

	private String nombreDeServicio(Long id) {
		return id == null ? "este servicio"
				: servicio.porId(id).map(Servicio::nombre).orElse("este servicio");
	}

	private String nombreDeVariante(long id) {
		return servicio.todos().stream()
			.map(Servicio::variantes)
			.flatMap(List::stream)
			.filter(v -> v.id() == id)
			.map(VarianteServicio::nombre)
			.findFirst()
			.orElse("");
	}

	private void pintar(Model modelo, FormularioCatalogo form, FormularioCatalogo edicion,
			Map<String, String> errores, String aviso, FormularioTramos tramosCapturado) {
		modelo.addAttribute("servicios", servicio.todos());
		modelo.addAttribute("tipos", TipoCalculo.values());
		modelo.addAttribute("ayudas", AYUDAS);
		modelo.addAttribute("form", form);
		modelo.addAttribute("edicion", edicion);
		modelo.addAttribute("edicionTitulo", tituloDeEdicion(edicion));
		modelo.addAttribute("errores", errores);
		modelo.addAttribute("aviso", aviso);
		// Con tramos capturados, la tarjeta repinta esos valores en vez de los
		// de la base; sin captura (nulo) manda lo guardado.
		modelo.addAttribute("tramos", tramosCapturado);
		modelo.addAttribute("captura", captura);
	}

	private Usuario actor(Authentication autenticacion) {
		return usuarios.porUsername(autenticacion.getName())
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	/** El motivo como continuación de la frase: minúscula inicial. */
	private static String enMinuscula(String motivo) {
		if (motivo == null || motivo.isEmpty()) {
			return motivo;
		}
		return Character.toLowerCase(motivo.charAt(0)) + motivo.substring(1);
	}

}
