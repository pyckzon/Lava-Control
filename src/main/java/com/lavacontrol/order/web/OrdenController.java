package com.lavacontrol.order.web;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.order.EstadoOrden;
import com.lavacontrol.order.LineaCalculada;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.Orden;
import com.lavacontrol.order.OrdenCalculada;
import com.lavacontrol.order.OrdenEnLista;
import com.lavacontrol.order.OrdenItem;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.Peso;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.web.Captura;
import com.lavacontrol.shared.web.Formato;
import com.lavacontrol.ticket.ColaImpresion;
import com.lavacontrol.ticket.EstadoTrabajo;
import com.lavacontrol.ticket.TicketCopy;
import com.lavacontrol.ticket.TrabajoImpresion;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pantallas de órdenes (spec §14): captura en una sola página con cliente y
 * líneas en línea (ADR-047), búsqueda con filtros y detalle con las
 * acciones de estado de §9. Operador y administrador; Soporte queda fuera por
 * la matriz de {@code SecurityConfig} y el servicio vuelve a comprobarlo.
 *
 * <p>Nada de JS propio: las líneas se agregan con HTMX contra
 * {@code /ordenes/nueva/lineas} y el total siempre lo recalcula el servidor
 * con {@code CalculadoraOrden}; un total del navegador no viaja ni se acepta.
 * El guardado responde 422 con la nota repintada (patrón de
 * {@code CatalogoController}), y los errores de permiso o de regla que no se
 * capturan aquí los traduce {@code ErroresWeb} a 403/422.</p>
 */
@Controller
@RequestMapping("/ordenes")
public class OrdenController {

	/** Textos de las líneas capturadas; el formato de pantalla vive aquí. */
	private static final Formato FORMATO = new Formato();

	private final OrdenService ordenes;
	private final CatalogoService catalogo;
	private final ClienteService clientes;
	private final UsuarioRepository usuarios;
	private final ColaImpresion tickets;

	public OrdenController(OrdenService ordenes, CatalogoService catalogo,
			ClienteService clientes, UsuarioRepository usuarios, ColaImpresion tickets) {
		this.ordenes = ordenes;
		this.catalogo = catalogo;
		this.clientes = clientes;
		this.usuarios = usuarios;
		this.tickets = tickets;
	}

	// ----------------------------------------------------------- pantallas

	/** Captura: una sola página con cliente, líneas y total (UX §4). */
	@GetMapping("/nueva")
	public String nueva(Model modelo) {
		pintarCaptura(modelo, new FormularioOrden(), Map.of(), null);
		return "ordenes/nueva";
	}

	/** Búsqueda de órdenes por folio, cliente, estado y fecha (§14). */
	@GetMapping
	public String lista(@RequestParam(name = "folio", required = false) String folio,
			@RequestParam(name = "q", required = false) String consulta,
			@RequestParam(name = "estado", required = false) String estado,
			@RequestParam(name = "fecha", required = false) String fecha,
			Authentication autenticacion, Model modelo) {
		LocalDate dia = null;
		boolean fechaInvalida = false;
		if (fecha != null && !fecha.isBlank()) {
			try {
				dia = LocalDate.parse(fecha);
			}
			catch (DateTimeParseException ex) {
				fechaInvalida = true;
			}
		}
		List<OrdenEnLista> resultados = ordenes.buscar(folio, consulta, estado, dia,
				actor(autenticacion));
		modelo.addAttribute("resultados", resultados);
		modelo.addAttribute("folio", folio == null ? "" : folio);
		modelo.addAttribute("consulta", consulta == null ? "" : consulta);
		modelo.addAttribute("estado", estado == null ? "" : estado);
		modelo.addAttribute("fecha", fecha == null ? "" : fecha);
		modelo.addAttribute("fechaInvalida", fechaInvalida);
		modelo.addAttribute("estados", List.of(EstadoOrden.values()));
		return "ordenes/lista";
	}

	/** Detalle con el snapshot de líneas, el total y las acciones de §9. */
	@GetMapping("/{folio}")
	public String detalle(@PathVariable String folio,
			@RequestParam(name = "aviso", required = false) String aviso,
			Authentication autenticacion, Model modelo) {
		Usuario actor = actor(autenticacion);
		Orden orden = ordenes.porFolio(folio, actor);
		boolean pendiente = ordenes.costuraPendiente(orden);
		boolean esAdmin = actor.rol() == Rol.ADMINISTRADOR;
		// La acción primaria solo existe si va a poder usarse (UX §8): sin
		// acciones disponibles, el foco cae en "Volver".
		boolean hayAccion = !orden.estado().esTerminal()
				&& (((orden.estado() == EstadoOrden.RECIBIDA
						|| orden.estado() == EstadoOrden.EN_PROCESO) && !pendiente)
						|| (orden.estado() == EstadoOrden.LISTA && esAdmin));
		modelo.addAttribute("orden", orden);
		modelo.addAttribute("cliente", clienteDe(orden.clienteId()));
		modelo.addAttribute("costuraPendiente", pendiente);
		modelo.addAttribute("hayAccion", hayAccion);
		modelo.addAttribute("tickets", vistasDeTickets(orden.id()));
		modelo.addAttribute("aviso", aviso == null ? null : mensajeDe(aviso, orden.folio()));
		return "ordenes/detalle";
	}

	// ------------------------------------------------------------ escrituras

	/**
	 * Guarda la orden con el actor autenticado. Cualquier regla incumplida
	 * responde 422 con la nota repintada y <strong>no</strong> se crea nada
	 * (spec §16.3); el total lo vuelve a calcular el servidor.
	 */
	@PostMapping("/nueva")
	public String guardar(@ModelAttribute("form") FormularioOrden form,
			Authentication autenticacion, Model modelo, HttpServletResponse respuesta) {
		try {
			if (form.getClienteId() == null) {
				throw new ReglaNegocioException(
						"Seleccione un cliente antes de guardar la orden.");
			}
			String folio = ordenes.crear(form.getClienteId(), lineasDelFormulario(form), null,
					null, actor(autenticacion));
			return "redirect:/ordenes/" + folio + "?aviso=guardada";
		}
		catch (ReglaNegocioException e) {
			respuesta.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
			String clave = form.getClienteId() == null ? "clienteId" : "lineas";
			pintarCaptura(modelo, form, Map.of(clave, e.getMessage()), null);
			return "ordenes/nueva";
		}
	}

	/**
	 * Edición de líneas (spec §14): solo mientras la orden esté en
	 * {@code RECIBIDA}. En cualquier otro estado el GET manda al detalle con
	 * el aviso y el POST lo rechaza el dominio con 422. Las líneas se
	 * precargan desde el snapshot persistido y se reutiliza la misma zona de
	 * la captura, con sus ocultos {@code lineas[i].*}.
	 */
	@GetMapping("/{folio}/editar")
	public String editar(@PathVariable String folio, Authentication autenticacion,
			Model modelo) {
		Usuario actor = actor(autenticacion);
		Orden orden = ordenes.porFolio(folio, actor);
		if (orden.estado() != EstadoOrden.RECIBIDA) {
			return "redirect:/ordenes/" + orden.folio() + "?aviso=noEditable";
		}
		FormularioOrden form = aFormulario(orden);
		pintarZona(modelo, form, null, null);
		modelo.addAttribute("folio", orden.folio());
		modelo.addAttribute("errores", Map.of());
		return "ordenes/editar";
	}

	/**
	 * Guarda la edición: mismas reglas que el alta —el total siempre lo
	 * recalcula el servidor— y 422 con la nota repintada si algo no cumple
	 * (por ejemplo, la orden ya no está en RECIBIDA).
	 */
	@PostMapping("/{folio}/editar")
	public String guardarEdicion(@PathVariable String folio,
			@ModelAttribute("form") FormularioOrden form, Authentication autenticacion,
			Model modelo, HttpServletResponse respuesta) {
		try {
			Orden editada = ordenes.editar(folio, lineasDelFormulario(form),
					actor(autenticacion));
			return "redirect:/ordenes/" + editada.folio() + "?aviso=editada";
		}
		catch (ReglaNegocioException e) {
			respuesta.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
			pintarZona(modelo, form, null, null);
			modelo.addAttribute("folio", folio);
			modelo.addAttribute("errores", Map.of("lineas", e.getMessage()));
			return "ordenes/editar";
		}
	}

	/**
	 * Quita una línea de la zona y la repinta con el total recalculado
	 * (HTMX): mismo flujo que el alta, sin guardar todavía. Es estado sin
	 * servidor: funciona igual en la captura y en la edición.
	 */
	@PostMapping("/quitar-linea")
	public String quitarLinea(@RequestParam(name = "quitar", required = false) Integer indice,
			@ModelAttribute("form") FormularioOrden form, Model modelo) {
		try {
			if (indice == null || indice < 0 || indice >= form.getLineas().size()) {
				throw new ReglaNegocioException("La línea a quitar no existe.");
			}
			form.getLineas().remove(indice.intValue());
			pintarZona(modelo, form, null, null);
		}
		catch (ReglaNegocioException | NoEncontradoException e) {
			pintarZona(modelo, form, e.getMessage(), null);
		}
		return "fragments/orden :: zonaLineas";
	}

	/**
	 * Agrega una línea a la nota sin guardar la orden (HTMX): valida con la
	 * misma resolución que el guardado y devuelve la zona completa —filas,
	 * alta y resumen— para reemplazarla. Los fallos se muestran en la propia
	 * zona con 200, porque HTMX solo intercambia respuestas 2xx: ahí entran
	 * las reglas de negocio y también un servicio que ya no existe.
	 */
	@PostMapping("/nueva/lineas")
	public String agregarLinea(@ModelAttribute("form") FormularioOrden form, Model modelo) {
		try {
			LineaSolicitada nueva = nuevaLinea(form);
			List<LineaSolicitada> completas = new ArrayList<>(aLineas(form));
			completas.add(nueva);
			// Una sola carga y cálculo: esta vista previa también valida, y su
			// resultado se repinta tal cual, sin calcular dos veces.
			OrdenCalculada calculada = ordenes.previsualizar(completas);
			form.getLineas().add(aFila(nueva));
			limpiarLineaNueva(form);
			pintarZona(modelo, form, null, calculada);
		}
		catch (ReglaNegocioException | NoEncontradoException e) {
			pintarZona(modelo, form, e.getMessage(), null);
		}
		return "fragments/orden :: zonaLineas";
	}

	/** Campos de la línea según el tipo de servicio (HTMX). */
	@GetMapping("/nueva/campos")
	public String campos(@RequestParam(name = "servicioId", required = false) Long servicioId,
			Model modelo) {
		modelo.addAttribute("servicio",
				servicioId == null ? null : catalogo.porId(servicioId).orElse(null));
		modelo.addAttribute("form", new FormularioOrden());
		return "fragments/orden :: camposLinea";
	}

	/** RECIBIDA → EN_PROCESO (operador y administrador, §9). */
	@PostMapping("/{folio}/procesar")
	public String pasarAProcesada(@PathVariable String folio, Authentication autenticacion) {
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=procesada";
	}

	/** EN_PROCESO → LISTA (operador y administrador, §9). */
	@PostMapping("/{folio}/lista")
	public String pasarALista(@PathVariable String folio, Authentication autenticacion) {
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=lista";
	}

	/** LISTA → EN_PROCESO: reproceso, solo administrador (§9, ADR-041). */
	@PostMapping("/{folio}/reproceso")
	public String reprocesar(@PathVariable String folio, Authentication autenticacion) {
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=reproceso";
	}

	/**
	 * → CANCELADA: solo administrador y con motivo obligatorio (§9). El motivo
	 * llega sin exigir en la petición para que la regla —y su 422— viva en el
	 * dominio.
	 */
	@PostMapping("/{folio}/cancelar")
	public String cancelar(@PathVariable String folio,
			@RequestParam(name = "motivo", required = false) String motivo,
			Authentication autenticacion) {
		ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, motivo, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=cancelada";
	}

	/**
	 * Reimprime una copia (spec §11.4): operador y administrador —Soporte
	 * queda fuera por el matcher de {@code /ordenes/**}—. El dominio vuelve a
	 * validar el rol y la elegibilidad de la copia; sin copia imprimible la
	 * regla responde 422 con el motivo.
	 */
	@PostMapping("/{folio}/tickets/{copia}/reimprimir")
	public String reimprimir(@PathVariable String folio, @PathVariable TicketCopy copia,
			Authentication autenticacion) {
		ordenes.reimprimirTicket(folio, copia, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=reimpresion";
	}

	// ------------------------------------------------------------ apoyo

	/**
	 * Pinta la captura completa: zona de líneas (con la vista previa del
	 * total), el error del resumen, el cliente ya elegido y el servicio
	 * seleccionado para repintar sus campos.
	 */
	private void pintarCaptura(Model modelo, FormularioOrden form,
			Map<String, String> errores, String errorLinea) {
		pintarZona(modelo, form, errorLinea, null);
		modelo.addAttribute("errores", errores);
		modelo.addAttribute("cliente", clienteDe(form.getClienteId()));
	}

	/**
	 * Pinta la zona de líneas con la vista previa del cálculo: subtotales por
	 * línea, total e IVA. {@code calculadaPrevia} viene del alta cuando ya se
	 * calculó (una sola carga por petición); si hay que calcular y las líneas
	 * ya capturadas dejan de hacerlo —por ejemplo, un precio que cambió— se
	 * muestran sin subtotal y el error queda arriba.
	 */
	private void pintarZona(Model modelo, FormularioOrden form, String errorLinea,
			OrdenCalculada calculadaPrevia) {
		List<Dinero> subtotales = null;
		Dinero total = null;
		Dinero iva = null;
		List<LineaSolicitada> lineas = aLineas(form);
		if (lineas.isEmpty()) {
			subtotales = List.of();
			total = Dinero.CERO;
			iva = Dinero.CERO;
		}
		else if (calculadaPrevia != null) {
			subtotales = calculadaPrevia.lineas().stream().map(LineaCalculada::subtotal).toList();
			total = calculadaPrevia.total();
			iva = calculadaPrevia.iva();
		}
		else {
			try {
				OrdenCalculada calculada = ordenes.previsualizar(lineas);
				subtotales = calculada.lineas().stream().map(LineaCalculada::subtotal).toList();
				total = calculada.total();
				iva = calculada.iva();
			}
			catch (ReglaNegocioException | NoEncontradoException ex) {
				// Se deja el resumen sin montos: el error se muestra arriba.
			}
		}
		Servicio servicio = null;
		if (form.getServicioId() != null) {
			servicio = catalogo.porId(form.getServicioId()).orElse(null);
		}
		modelo.addAttribute("form", form);
		modelo.addAttribute("servicios", catalogo.vendibles());
		modelo.addAttribute("servicio", servicio);
		modelo.addAttribute("subtotales", subtotales);
		modelo.addAttribute("total", total);
		modelo.addAttribute("iva", iva);
		modelo.addAttribute("errorLinea", errorLinea);
	}

	/**
	 * La línea nueva, como {@link LineaSolicitada}: el texto se convierte aquí
	 * (kg → gramos, pesos → centavos) y las reglas —incluida la conversión de
	 * la descripción de costura— las aplica el dominio en la vista previa y en
	 * el guardado, nunca JS.
	 */
	private LineaSolicitada nuevaLinea(FormularioOrden form) {
		if (form.getServicioId() == null) {
			throw new ReglaNegocioException("Elija un servicio para agregar la línea.");
		}
		Servicio servicio = catalogo.porId(form.getServicioId())
			.orElseThrow(() -> new NoEncontradoException("Servicio no encontrado."));
		VarianteServicio variante = null;
		if (form.getVarianteId() != null) {
			variante = servicio.variantes().stream()
				.filter(opcion -> opcion.id() == form.getVarianteId())
				.findFirst()
				.orElseThrow(() -> new NoEncontradoException("Variante no encontrada."));
		}

		long pesoGramos = 0;
		int cantidad = 1;
		int cargas = 1;
		long montoCentavos = 0;
		String descripcion;
		if (servicio.tipo() == TipoCalculo.POR_KG) {
			pesoGramos = gramos(form.getPeso());
			cargas = entero(form.getCargas(), "Las cargas");
			descripcion = servicio.nombre() + " " + FORMATO.kilogramos(pesoGramos);
		}
		else if (servicio.tipo() == TipoCalculo.PRECIO_VARIABLE) {
			montoCentavos = centavos(form.getMonto());
			descripcion = form.getDescripcion();
		}
		else {
			cantidad = entero(form.getCantidad(), "La cantidad");
			descripcion = servicio.nombre() + (variante != null ? " " + variante.nombre() : "")
					+ " x " + cantidad;
		}
		return new LineaSolicitada(servicio.id(), variante == null ? null : variante.id(),
				cantidad, pesoGramos, cargas, descripcion, null, montoCentavos);
	}

	/** Las filas ocultas de la nota, ya en unidades de dominio. */
	private static List<LineaSolicitada> aLineas(FormularioOrden form) {
		List<LineaSolicitada> lineas = new ArrayList<>(form.getLineas().size());
		for (FormularioLinea fila : form.getLineas()) {
			lineas.add(new LineaSolicitada(
					fila.getServicioId() == null ? 0 : fila.getServicioId(),
					fila.getVarianteId(),
					fila.getCantidad() == null ? 0 : fila.getCantidad(),
					fila.getPesoGramos() == null ? 0 : fila.getPesoGramos(),
					fila.getCargas() == null ? 0 : fila.getCargas(),
					fila.getDescripcion(), null,
					fila.getMontoCentavos() == null ? 0 : fila.getMontoCentavos()));
		}
		return lineas;
	}

	/**
	 * Las líneas del formulario como pide guardar: si el bloque «Agregar
	 * línea» tiene un servicio elegido es que la línea empezó pero no se
	 * agregó —el total mostrado no la incluía— y se rechaza en lugar de
	 * guardarla a escondidas (paridad entre lo mostrado y lo guardado). La
	 * línea ya agregada viaja en los ocultos {@code lineas[i].*}.
	 */
	private List<LineaSolicitada> lineasDelFormulario(FormularioOrden form) {
		if (form.getServicioId() != null) {
			throw new ReglaNegocioException(
					"Agregue la línea con el botón Agregar línea antes de guardar.");
		}
		return aLineas(form);
	}

	/**
	 * Las líneas persistidas de una orden, como filas precargadas de la
	 * edición. El monto capturado solo se emite cuando el servicio es
	 * {@code PRECIO_VARIABLE} —el tipo se resuelve del catálogo, no se infiere
	 * de la variante—; en los demás tipos viaja en 0 (spec §7).
	 */
	private FormularioOrden aFormulario(Orden orden) {
		Map<Long, TipoCalculo> tipos = new LinkedHashMap<>();
		for (Servicio servicio : catalogo.todos()) {
			tipos.put(servicio.id(), servicio.tipo());
		}
		FormularioOrden form = new FormularioOrden();
		for (OrdenItem item : orden.items()) {
			FormularioLinea fila = new FormularioLinea();
			fila.setServicioId(item.servicioId());
			fila.setVarianteId(item.varianteId());
			fila.setCantidad(item.cantidad());
			fila.setPesoGramos(item.peso().gramos());
			fila.setCargas(item.cargas());
			fila.setDescripcion(item.descripcion());
			fila.setMontoCentavos(
					tipos.get(item.servicioId()) == TipoCalculo.PRECIO_VARIABLE
							? item.precioUnitario().centavos() : 0);
			form.getLineas().add(fila);
		}
		return form;
	}

	/** La línea recién validada, como fila oculta de la nota. */
	private static FormularioLinea aFila(LineaSolicitada linea) {
		FormularioLinea fila = new FormularioLinea();
		fila.setServicioId(linea.servicioId());
		fila.setVarianteId(linea.varianteId());
		fila.setCantidad(linea.cantidad());
		fila.setPesoGramos(linea.pesoGramos());
		fila.setMontoCentavos(linea.montoCentavos());
		fila.setDescripcion(linea.descripcion());
		fila.setCargas(linea.cargas());
		return fila;
	}

	private static void limpiarLineaNueva(FormularioOrden form) {
		form.setServicioId(null);
		form.setVarianteId(null);
		form.setPeso(null);
		form.setCantidad(null);
		form.setMonto(null);
		form.setDescripcion(null);
		form.setCargas(null);
	}

	/** Peso en kg como texto → gramos; vacío = 0, que lo rechaza el dominio. */
	private static long gramos(String texto) {
		String limpio = texto == null ? "" : texto.trim();
		if (limpio.isEmpty()) {
			return 0;
		}
		BigDecimal kilos;
		try {
			kilos = new BigDecimal(limpio);
		}
		catch (NumberFormatException ex) {
			throw new ReglaNegocioException("El peso debe ser un número.");
		}
		try {
			return Peso.deKilogramos(kilos).gramos();
		}
		catch (IllegalArgumentException ex) {
			throw new ReglaNegocioException(
					"El peso debe ser un número positivo con hasta 3 decimales.");
		}
	}

	/**
	 * Monto en pesos como texto → centavos; vacío = 0, que lo rechaza el
	 * dominio. La lectura es la misma que en el catálogo
	 * ({@link com.lavacontrol.shared.web.Captura}): {@code $} opcional, comas
	 * de miles y hasta 2 decimales (revisión L3); el texto de error sigue
	 * siendo el de esta pantalla.
	 */
	private static long centavos(String texto) {
		Captura.Resultado capturado = Captura.aCentavos(texto);
		if (capturado.sinDato()) {
			return 0;
		}
		return switch (capturado.fallo()) {
			case NO_NUMERICO -> throw new ReglaNegocioException("El monto debe ser un número.");
			case DECIMALES -> throw new ReglaNegocioException(
					"El monto admite como máximo 2 decimales.");
			case NEGATIVO -> throw new ReglaNegocioException("El monto no puede ser negativo.");
			case RANGO -> throw new ReglaNegocioException("El monto está fuera de rango.");
			default -> capturado.valor();
		};
	}

	/** Número entero como texto; vacío = 0, que lo rechaza el dominio. */
	private static int entero(String texto, String campo) {
		String limpio = texto == null ? "" : texto.trim();
		if (limpio.isEmpty()) {
			return 0;
		}
		try {
			return Integer.parseInt(limpio);
		}
		catch (NumberFormatException ex) {
			throw new ReglaNegocioException(campo + " debe ser un número entero.");
		}
	}

	/**
	 * Los tickets de la orden, una fila por copia: estado del original, del
	 * último trabajo, cuántas reimpresiones lleva y si admite reimprimir —
	 * solo cuando el último trabajo quedó {@code IMPRESO} o {@code FALLIDO}
	 * (spec §11.4). Sin trabajos (por ejemplo, costura pendiente) no hay
	 * filas y la sección no se muestra.
	 */
	private List<TicketVista> vistasDeTickets(long ordenId) {
		Map<TicketCopy, TrabajoImpresion> originales = new EnumMap<>(TicketCopy.class);
		Map<TicketCopy, TrabajoImpresion> ultimos = new EnumMap<>(TicketCopy.class);
		Map<TicketCopy, Integer> reimpresiones = new EnumMap<>(TicketCopy.class);
		for (TrabajoImpresion trabajo : tickets.trabajosDe(ordenId)) {
			ultimos.put(trabajo.copia(), trabajo);
			if (trabajo.esOriginal()) {
				originales.put(trabajo.copia(), trabajo);
			}
			else {
				reimpresiones.merge(trabajo.copia(), 1, Integer::sum);
			}
		}
		List<TicketVista> vistas = new ArrayList<>();
		for (TicketCopy copia : TicketCopy.values()) {
			TrabajoImpresion original = originales.get(copia);
			if (original == null) {
				continue;
			}
			TrabajoImpresion ultimo = ultimos.get(copia);
			vistas.add(new TicketVista(copia, original.estado(), ultimo.estado(),
					reimpresiones.getOrDefault(copia, 0), ultimo.estado().esImprimible()));
		}
		return vistas;
	}

	/** Fila de la sección de tickets del detalle. */
	record TicketVista(TicketCopy copia, EstadoTrabajo estadoOriginal,
			EstadoTrabajo estadoUltimo, int reimpresiones, boolean reimpresible) {
	}

	private Cliente clienteDe(Long clienteId) {
		if (clienteId == null) {
			return null;
		}
		try {
			return clientes.porId(clienteId);
		}
		catch (NoEncontradoException ex) {
			return null;
		}
	}

	private static String mensajeDe(String clave, String folio) {
		return switch (clave) {
			case "guardada" -> "La orden " + folio + " se guardó correctamente.";
			case "editada" -> "La orden " + folio + " se actualizó correctamente.";
			case "noEditable" -> "Solo se pueden editar las órdenes en estado Recibida.";
			case "procesada" -> "La orden pasó a EN_PROCESO.";
			case "lista" -> "La orden cambió a LISTA.";
			case "reproceso" -> "La orden volvió a EN_PROCESO.";
			case "cancelada" -> "La orden fue cancelada.";
			case "reimpresion" -> "La reimpresión se envió a la impresora.";
			default -> null;
		};
	}

	private Usuario actor(Authentication autenticacion) {
		return usuarios.porUsername(autenticacion.getName())
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
