package com.lavacontrol.order.web;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.clientes.Cliente;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.clientes.TelefonoDuplicadoException;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.order.CalculadoraDomicilio;
import com.lavacontrol.order.EstadoOrden;
import com.lavacontrol.order.LineaCalculada;
import com.lavacontrol.order.LineaSolicitada;
import com.lavacontrol.order.MetodoPago;
import com.lavacontrol.order.ModoDomicilio;
import com.lavacontrol.order.Orden;
import com.lavacontrol.order.PagoSolicitado;
import com.lavacontrol.order.OrdenCalculada;
import com.lavacontrol.order.OrdenEnLista;
import com.lavacontrol.order.OrdenItem;
import com.lavacontrol.order.OrdenService;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.ReglaNegocioException;
import com.lavacontrol.shared.Telefono;
import com.lavacontrol.shared.ValidacionException;
import com.lavacontrol.shared.web.Captura;
import com.lavacontrol.shared.web.Formato;
import com.lavacontrol.ticket.ColaImpresion;
import com.lavacontrol.ticket.EstadoTrabajo;
import com.lavacontrol.ticket.TicketCopy;
import com.lavacontrol.ticket.TicketDoc;
import com.lavacontrol.ticket.TicketRenderer;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pantallas de órdenes (spec §14, ADR-055): la captura y la edición son una
 * <strong>nota por botones</strong> —los botones se derivan del catálogo
 * {@code vendible()} sin recompilar— y la nota resultante es estado del
 * formulario: cada fila viaja como campos de su propia fila y agregar,
 * quitar o editar la repinta con HTMX contra
 * {@code POST /ordenes/vista-previa}, siempre con el total recalculado por
 * el servidor. El domicilio se adelanta con su panel de km (ADR-055).
 *
 * <p>Nada de JS propio: el repinto restaura foco y cursor desde
 * {@code lava.js}; los errores de celda se pintan junto a su campo y bloquean
 * el guardado con 422 conservando lo capturado; los de regla los traduce
 * {@code ErroresWeb} a 403/422.</p>
 */
@Controller
@RequestMapping("/ordenes")
public class OrdenController {

	/** Sin ninguna fila con importe: el guardado se bloquea con este texto. */
	private static final String SIN_SERVICIOS =
			"Agregue al menos un servicio con los botones de arriba.";

	private static final Formato FORMATO = new Formato();

	private final OrdenService ordenes;
	private final CatalogoService catalogo;
	private final ClienteService clientes;
	private final UsuarioRepository usuarios;
	private final ColaImpresion tickets;
	private final TicketRenderer renderizador;
	private final Reloj reloj;

	public OrdenController(OrdenService ordenes, CatalogoService catalogo,
			ClienteService clientes, UsuarioRepository usuarios, ColaImpresion tickets,
			TicketRenderer renderizador, Reloj reloj) {
		this.ordenes = ordenes;
		this.catalogo = catalogo;
		this.clientes = clientes;
		this.usuarios = usuarios;
		this.tickets = tickets;
		this.renderizador = renderizador;
		this.reloj = reloj;
	}

	// ----------------------------------------------------------- pantallas

	/** Captura: nota vacía, botones del catálogo, cliente y total (UX §4). */
	@GetMapping("/nueva")
	public String nueva(Model modelo) {
		NotaBotones.Nota nota = nota().dePosteado(List.of());
		FormularioOrden form = new FormularioOrden();
		// Fecha por defecto (ADR-061): precarga editable en la captura.
		String fechaDefecto = ordenes.fechaEntregaPorDefecto().toString();
		form.setFechaEntrega(fechaDefecto);
		pintar(modelo, form, nota, Map.of(), fechaDefecto, true, null, false, null, 0L, 0L);
		return "ordenes/nueva";
	}

	/** Búsqueda de órdenes por folio, cliente, estado, fecha y predicados (§14, Tanda B). */
	@GetMapping
	public String lista(@RequestParam(name = "folio", required = false) String folio,
			@RequestParam(name = "q", required = false) String consulta,
			@RequestParam(name = "estado", required = false) String estado,
			@RequestParam(name = "fecha", required = false) String fecha,
			@RequestParam(name = "secadoPendiente", required = false) Boolean secadoPendiente,
			@RequestParam(name = "costuraPendiente", required = false) Boolean costuraPendiente,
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
				Boolean.TRUE.equals(secadoPendiente), Boolean.TRUE.equals(costuraPendiente),
				actor(autenticacion));
		modelo.addAttribute("resultados", resultados);
		modelo.addAttribute("folio", folio == null ? "" : folio);
		modelo.addAttribute("consulta", consulta == null ? "" : consulta);
		modelo.addAttribute("estado", estado == null ? "" : estado);
		modelo.addAttribute("fecha", fecha == null ? "" : fecha);
		modelo.addAttribute("secadoPendiente", Boolean.TRUE.equals(secadoPendiente));
		modelo.addAttribute("costuraPendiente", Boolean.TRUE.equals(costuraPendiente));
		modelo.addAttribute("hoy", ordenes.hoy());
		modelo.addAttribute("fechaInvalida", fechaInvalida);
		modelo.addAttribute("estados", List.of(EstadoOrden.values()));
		return "ordenes/lista";
	}

	/** Detalle con el snapshot de líneas, el total, tickets y acciones de §9. */
	@GetMapping("/{folio}")
	public String detalle(@PathVariable String folio,
			@RequestParam(name = "aviso", required = false) String aviso,
			@RequestParam(name = "n", required = false) Integer n,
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
		List<TrabajoImpresion> trabajos = tickets.trabajosDe(orden.id());
		modelo.addAttribute("orden", orden);
		modelo.addAttribute("cliente", clienteDe(orden.clienteId()));
		modelo.addAttribute("costuraPendiente", pendiente);
		modelo.addAttribute("hayAccion", hayAccion);
		List<TicketVista> vistasTickets = vistasDeTickets(trabajos);
		modelo.addAttribute("tickets", vistasTickets);
		// Aviso de reimpresión (ADR-056): la orden cambió —edición o
		// estado— después de la última impresión.
		modelo.addAttribute("ticketsDesactualizados",
				cambioDespuesDeImpresion(orden, trabajos));
		modelo.addAttribute("hayReimprimibles", vistasTickets.stream()
			.anyMatch(TicketVista::reimpresible));
		modelo.addAttribute("pagos", ordenes.pagosDe(orden.folio(), actor));
		modelo.addAttribute("historial", ordenes.historial(orden.folio(), actor));
		var cargoAlm = ordenes.cargoAlmacenamiento(orden);
		modelo.addAttribute("almacenamientoDias", cargoAlm.dias());
		modelo.addAttribute("almacenamientoCentavos", cargoAlm.centavos());
		modelo.addAttribute("lineasPorPesar", lineasPorPesar(orden));
		String avisoTexto = aviso == null ? null : mensajeDe(aviso, orden.folio());
		if ("reimpresionTotal".equals(aviso)) {
			int total = n == null ? 0 : n;
			avisoTexto = total > 0
					? "Se reimprimieron " + total + " copia(s) de los tickets."
					: "No había tickets para reimprimir.";
		}
		modelo.addAttribute("aviso", avisoTexto);
		return "ordenes/detalle";
	}

	/**
	 * ¿La última impresión quedó por debajo del último cambio de la orden?
	 * Cualquier edición o transición posterior a la impresión deja el papel
	 * desactualizado —CONTROL hasta imprime el estado— y manda a reimprimir
	 * (ADR-056). Sin trabajos impresos no hay nada que avisar.
	 */
	private static boolean cambioDespuesDeImpresion(Orden orden,
			List<TrabajoImpresion> trabajos) {
		long ultimaImpresion = trabajos.stream()
			.map(TrabajoImpresion::impresoAt)
			.filter(Objects::nonNull)
			.mapToLong(Instant::toEpochMilli)
			.max()
			.orElse(-1L);
		return ultimaImpresion >= 0
				&& orden.actualizadoAt().toEpochMilli() > ultimaImpresion;
	}

	/**
	 * Números de línea con secado «por pesar en seco» (ADR-056): el detalle
	 * los muestra como «Por pesar» en vez de un kilaje o importe engañoso.
	 */
	private Set<Integer> lineasPorPesar(Orden orden) {
		Set<Long> idsSecado = new HashSet<>();
		for (Servicio servicio : catalogo.todos()) {
			if ("SECADO".equals(servicio.codigo())) {
				idsSecado.add(servicio.id());
			}
		}
		Set<Integer> pendientes = new HashSet<>();
		for (OrdenItem item : orden.items()) {
			if (idsSecado.contains(item.servicioId()) && item.peso().esCero()) {
				pendientes.add(item.linea());
			}
		}
		return pendientes;
	}

	// ------------------------------------------------------- botones (§14)

	/**
	 * Nivel 2 o 3 de los botones (HTMX): con {@code grupo} muestra sus
	 * servicios; con {@code servicio}, la gramática que le corresponde —panel
	 * de kilos, panel de concepto y costo, o nivel 3 de variantes—. Sin
	 * parámetros devuelve vacío: el nivel 1 ya está en la página.
	 */
	@GetMapping("/botones")
	public String botones(@RequestParam(name = "grupo", required = false) String grupo,
			@RequestParam(name = "servicio", required = false) Long servicioId, Model modelo) {
		MenuBotones menu = menu();
		if (servicioId != null) {
			MenuBotones.ServicioMenu servicio = menu.servicio(servicioId);
			modelo.addAttribute("servicioMenu", servicio);
			modelo.addAttribute("errorMenu",
					servicio == null ? "El servicio no está disponible para vender." : null);
			return "fragments/orden :: nivelServicio";
		}
		modelo.addAttribute("servicios", grupo == null ? List.of() : menu.servicios(grupo));
		return "fragments/orden :: nivelGrupo";
	}

	/** Vista previa del costo de domicilion para los km tecleados (ADR-055). */
	@GetMapping("/domicilio")
	public String costoDomicilio(@ModelAttribute("form") FormularioOrden form, Model modelo) {
		modelo.addAttribute("costoDomicilio", textoCosto(form));
		return "fragments/orden :: costoDomicilio";
	}

	/** El panel de domicilio cargado por el botón inferior (ADR-055). */
	@GetMapping("/domicilio/panel")
	public String panelDomicilio(@ModelAttribute("form") FormularioOrden form, Model modelo) {
		atributosDePanel(modelo, form, null, false);
		modelo.addAttribute("oob", false);
		return "fragments/orden :: domicilio";
	}

	/**
	 * Completa los datos del cliente <strong>desde el panel de domicilio</strong>
	 * (ADR-058): dirección no vacía y teléfono exactamente de10 dígitos,
	 * persistidos con {@link ClienteService#editar} —misma auditoría
	 * {@code CLIENTE_EDITADO}— <strong>antes</strong> de calcular el costo.
	 * Los km y el modo tecleados no se pierden: el panel vuelve con el cargo
	 * y la tarjeta de la orden se repinta por OOB.
	 */
	@PostMapping("/domicilio/cliente")
	public String guardarDatosCliente(@ModelAttribute("form") FormularioOrden form,
			@RequestParam(name = "direccion", required = false) String direccion,
			@RequestParam(name = "telefono", required = false) String telefono,
			@RequestParam(name = "confirmar", required = false) String confirmar,
			Authentication autenticacion, Model modelo) {
		Map<String, String> errores = new LinkedHashMap<>();
		Cliente cliente = clienteDe(form.getClienteId());
		List<Cliente> coincidencias = List.of();
		boolean guardado = false;
		if (cliente == null) {
			errores.put("clienteId", "Elija un cliente antes de completar sus datos.");
		}
		else {
			// Validación de la entrega aquí mismo; el servicio revalida todo
			// y persiste con su auditoría (ADR-058).
			if (recortar(direccion).isEmpty()) {
				errores.put("direccion", "Escriba el domicilio del cliente para enviar a domicilio.");
			}
			if (!Telefono.exactosDiez(telefono)) {
				errores.put("telefono", Telefono.MENSAJE);
			}
			if (errores.isEmpty()) {
				try {
					clientes.editar(cliente.id(), cliente.nombre(), telefono, direccion,
							cliente.notas(), "true".equals(confirmar), actor(autenticacion));
					guardado = true;
				}
				catch (ValidacionException e) {
					errores.putAll(e.errores());
				}
				catch (TelefonoDuplicadoException e) {
					// Teléfono de otro cliente activo: no bloquea, pide
					// confirmación explícita como en /clientes (ADR-047);
					// el reenvío con confirmar=true guarda los datos.
					coincidencias = e.coincidencias();
				}
			}
		}
		atributosDePanel(modelo, form, null, true);
		// Con error o confirmación pendiente manda lo tecleado; al guardar,
		// los datos ya persistidos del cliente.
		if (!errores.isEmpty() || !coincidencias.isEmpty()) {
			modelo.addAttribute("datoClienteDireccion", recortar(direccion));
			modelo.addAttribute("datoClienteTelefono", recortar(telefono));
		}
		modelo.addAttribute("erroresDatosCliente", errores);
		modelo.addAttribute("coincidenciasDatosCliente", coincidencias);
		modelo.addAttribute("datosClientePorConfirmar", !coincidencias.isEmpty());
		// La tarjeta OOB solo se repinta cuando los datos quedaron guardados
		// (se relee de la base, ADR-058); con error o sin confirmar no cambia.
		modelo.addAttribute("clienteGuardado",
				guardado ? clienteDe(cliente.id()) : null);
		modelo.addAttribute("oob", false);
		return "fragments/orden :: datosClienteDomicilio";
	}

	// ------------------------------------------------------------ escrituras

	/**
	 * Guarda la orden con el actor autenticado. Cualquier celda inválida o
	 * regla incumplida responde 422 con la nota repintada y <strong>no</strong>
	 * se crea nada (spec §16.3); el total lo vuelve a calcular el servidor.
	 */
	@PostMapping("/nueva")
	public String guardar(@ModelAttribute("form") FormularioOrden form,
			Authentication autenticacion, Model modelo, HttpServletResponse respuesta) {
		NotaBotones.Nota nota = nota().dePosteado(form.getLineas());
		Map<String, String> errores = new LinkedHashMap<>(nota.errores());
		LocalDate fechaEntrega = fechaDe(form.getFechaEntrega(), errores);
		if (form.getClienteId() == null) {
			errores.put("clienteId", "Seleccione un cliente antes de guardar la orden.");
		}
		if (errores.isEmpty() && nota.lineas().isEmpty()) {
			errores.put("lineas", SIN_SERVICIOS);
		}
		PagoSolicitado pago = pagoDesdeFormulario(form, errores).pago();
		String errorDomicilio = null;
		if (errores.isEmpty()) {
			Long domicilioMetros;
			try {
				domicilioMetros = metrosDe(form.getDomicilioKm());
			}
			catch (ReglaNegocioException ex) {
				domicilioMetros = null;
				errorDomicilio = ex.getMessage();
			}
			if (errorDomicilio == null) {
				try {
					String folio = ordenes.crear(form.getClienteId(), nota.lineas(),
							fechaEntrega, null, domicilioMetros,
							modoDe(form.getDomicilioModo()), pago, actor(autenticacion));
					return "redirect:/ordenes/" + folio + "?aviso=guardada";
				}
				catch (ReglaNegocioException e) {
					errores.put(claveDe(e), e.getMessage());
				}
			}
		}
		respuesta.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
		pintar(modelo, form, nota, errores, form.getFechaEntrega(), true, errorDomicilio, false, null, 0L, 0L);
		return "ordenes/nueva";
	}

	/**
	 * Edición de la nota (spec §14, ADR-056): solo mientras la orden esté en
	 * {@code RECIBIDA} o {@code EN_PROCESO}. En cualquier otro estado el GET
	 * manda al detalle con el aviso y el POST lo rechaza el dominio con 422.
	 * Las filas se precargan desde el snapshot persistido y el resto (botones,
	 * domicilio) es igual que en la captura.
	 */
	@GetMapping("/{folio}/editar")
	public String editar(@PathVariable String folio, Authentication autenticacion,
			Model modelo) {
		Usuario actor = actor(autenticacion);
		Orden orden = ordenes.porFolio(folio, actor);
		if (orden.estado() != EstadoOrden.RECIBIDA
				&& orden.estado() != EstadoOrden.EN_PROCESO) {
			return "redirect:/ordenes/" + orden.folio() + "?aviso=noEditable";
		}
		FormularioOrden form = formularioDe(orden);
		NotaBotones.Nota nota = nota().deItems(orden.items());
		pintar(modelo, form, nota, Map.of(), fechaDe(orden), false, null, false,
				orden.promocionId(), orden.ahorro().centavos(), orden.anticipo().centavos());
		modelo.addAttribute("folio", orden.folio());
		return "ordenes/editar";
	}

	/**
	 * Guarda la edición: mismas reglas que la nota del alta —el total siempre
	 * lo recalcula el servidor— y 422 con la nota repintada si algo no cumple
	 * (por ejemplo, la orden ya no está en RECIBIDA).
	 */
	@PostMapping("/{folio}/editar")
	public String guardarEdicion(@PathVariable String folio,
			@ModelAttribute("form") FormularioOrden form, Authentication autenticacion,
			Model modelo, HttpServletResponse respuesta) {
		Usuario actor = actor(autenticacion);
		Orden orden = ordenes.porFolio(folio, actor);
		NotaBotones.Nota nota = nota().dePosteado(form.getLineas());
		Map<String, String> errores = new LinkedHashMap<>(nota.errores());
		if (errores.isEmpty() && nota.lineas().isEmpty()) {
			errores.put("lineas", SIN_SERVICIOS);
		}
		PagoSolicitado pago = pagoDesdeFormulario(form, errores).pago();
		String errorDomicilio = null;
		if (errores.isEmpty()) {
			Long domicilioMetros;
			try {
				domicilioMetros = metrosDe(form.getDomicilioKm());
			}
			catch (ReglaNegocioException ex) {
				domicilioMetros = null;
				errorDomicilio = ex.getMessage();
			}
			if (errorDomicilio == null) {
				try {
					Orden editada = ordenes.editar(folio, nota.lineas(), domicilioMetros,
							modoDe(form.getDomicilioModo()), pago, actor);
					return "redirect:/ordenes/" + editada.folio() + "?aviso=editada";
				}
				catch (ReglaNegocioException e) {
					errores.put(claveDe(e), e.getMessage());
				}
			}
		}
		respuesta.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
		pintar(modelo, form, nota, errores, fechaEntregaDe(folio, actor), false, errorDomicilio,
				false, orden.promocionId(), orden.ahorro().centavos(),
				orden.anticipo().centavos());
		modelo.addAttribute("folio", folio);
		return "ordenes/editar";
	}

	/**
	 * Repinto de la nota por HTMX: aplica la acción que traiga —agregar fila
	 * (botones), quitar fila, agregar/actualizar/quitar domicilio— y devuelve
	 * la nota recalculada; si hubo acción de domicilio, el panel llega como
	 * OOB para actualizarse sin tocar el resto de la página. Los errores de
	 * celda van junto a su campo y no bloquean el intercambio (200), porque
	 * HTMX solo cambia respuestas 2xx.
	 *
	 * @param folio presente solo desde la edición: la siguiente URL de repinto
	 */
	@PostMapping("/vista-previa")
	public String vistaPrevia(@ModelAttribute("form") FormularioOrden form,
			@RequestParam(name = "folio", required = false) String folio,
			@RequestParam(name = "agregar", required = false) String agregar,
			@RequestParam(name = "variante", required = false) String variante,
			@RequestParam(name = "peso", required = false) String peso,
			@RequestParam(name = "cargas", required = false) String cargas,
			@RequestParam(name = "cantidad", required = false) String cantidad,
			@RequestParam(name = "concepto", required = false) String concepto,
			@RequestParam(name = "costo", required = false) String costo,
			@RequestParam(name = "pendiente", required = false) String pendiente,
			@RequestParam(name = "quitar", required = false) Integer quitar,
			@RequestParam(name = "domicilio", required = false) String accionDomicilio,
			Authentication autenticacion, Model modelo) {
		boolean edicion = folio != null && !folio.isBlank();
		Orden ordenEdicion = edicion ? ordenes.porFolio(folio, actor(autenticacion)) : null;
		String fecha = edicion ? fechaDe(ordenEdicion) : form.getFechaEntrega();
		Map<String, String> acciones = new LinkedHashMap<>();
		boolean repintarPanel = false;
		String errorDomicilio = null;

		if (accionDomicilio != null) {
			repintarPanel = true;
			try {
				aplicarDomicilio(form, accionDomicilio);
			}
			catch (ReglaNegocioException ex) {
				errorDomicilio = ex.getMessage();
			}
		}
		// Anuncio para lector de pantalla (Fase 1.1): lo genera el servidor
		// tras la acción, con el total ya recalculado; la región aria-live
		// de la nota lo lee al repintarse.
		String anuncioBase = null;
		if (accionDomicilio != null && errorDomicilio == null) {
			anuncioBase = switch (accionDomicilio) {
				case "agregar" -> "Se agregó el servicio a domicilio";
				case "actualizar" -> "Se actualizó el servicio a domicilio";
				case "quitar" -> "Se quitó el servicio a domicilio";
				default -> null;
			};
		}
		if (quitar != null) {
			quitarFila(form, quitar, acciones);
			if (!acciones.containsKey("lineas")) {
				anuncioBase = "Se quitó una línea";
			}
		}
		if (agregar != null) {
			String nombreAgregado = agregarFila(form, agregar, variante, peso, cargas,
					cantidad, concepto, costo, "true".equals(pendiente), acciones);
			if (nombreAgregado != null) {
				anuncioBase = "Se agregó " + nombreAgregado;
			}
		}

		NotaBotones.Nota nota = nota().dePosteado(form.getLineas());
		Map<String, String> errores = new LinkedHashMap<>(nota.errores());
		errores.putAll(acciones);
		pintar(modelo, form, nota, errores, fecha, !edicion, errorDomicilio, repintarPanel,
				ordenEdicion == null ? null : ordenEdicion.promocionId(),
				ordenEdicion == null ? 0 : ordenEdicion.ahorro().centavos(),
				ordenEdicion == null ? 0 : ordenEdicion.anticipo().centavos());
		// La región aria-live vive FUERA de #nota (en la página) y este
		// anuncio la actualiza por OOB en el repinto. Sin total confiable no
		// hay anuncio (L1): errores pintados en la nota, o un «Agregar» que
		// no produjo línea calculable (carga por kilo sin peso), dejarían
		// un «Total $0.00» engañoso.
		@SuppressWarnings("unchecked")
		Map<String, String> pintados = (Map<String, String>) modelo.getAttribute("errores");
		boolean sinErrores = pintados == null || pintados.isEmpty();
		boolean agregadoSinLinea = agregar != null && anuncioBase != null
				&& nota.lineas().isEmpty();
		String anuncio = null;
		if (anuncioBase != null && sinErrores && !agregadoSinLinea) {
			Dinero total = (Dinero) modelo.getAttribute("total");
			anuncio = anuncioBase + ". Total " + FORMATO.pesos(total.centavos()) + ".";
		}
		modelo.addAttribute("anuncioNota", anuncio);
		if (edicion) {
			ajustarSaldoConAnticipoPrevio(modelo,
					ordenes.porFolio(folio, actor(autenticacion)).anticipo());
		}
		// El folio viaja como oculto de la nota: la siguiente repinta —y los
		// botones— lo reenvían sin llevarlo en la URL.
		modelo.addAttribute("folio", edicion ? folio : null);
		return "fragments/orden :: repinta";
	}

	/** Copia renderizada para la vista previa del ticket (F10, Tanda B). */
	record CopiaVista(String etiqueta, String texto, String barcodeSvg) {
	}

	/**
	 * SVG en línea del código de barras Code128 del folio (misma
	 * {@code BitMatrix} de ZXing que dibuja el PDF): rectángulos por
	 * columna ocupada, sin librerías JS nuevas.
	 */
	private static String barcodeSvg(String contenido) {
		com.google.zxing.common.BitMatrix matriz = new com.google.zxing.oned.Code128Writer()
			.encode(contenido, com.google.zxing.BarcodeFormat.CODE_128, 0, 0);
		StringBuilder svg = new StringBuilder();
		svg.append("<svg xmlns=\"http://www.w3.org/2000/svg\" class=\"ticket-barcode-svg\" viewBox=\"0 0 ")
			.append(matriz.getWidth()).append(" 48\" preserveAspectRatio=\"xMidYMid meet\" ")
			.append("role=\"img\" aria-label=\"Código de barras: ")
			.append(contenido.replace("&", "&amp;").replace("\"", "&quot;"))
			.append("\"><rect width=\"100%\" height=\"100%\" fill=\"#ffffff\"/>");
		for (int col = 0; col < matriz.getWidth(); col++) {
			if (matriz.get(col, 0)) {
				svg.append("<rect x=\"").append(col)
					.append("\" y=\"0\" width=\"1\" height=\"48\" fill=\"#000000\"/>");
			}
		}
		return svg.append("</svg>").toString();
	}

	/**
	 * Vista previa del ticket desde el formulario actual (F10, Tanda B):
	 * las tres copias renderizadas con {@link TicketRenderer} desde lo ya
	 * calculado por el servidor ({@code previsualizar}). No guarda, no
	 * consume folio y no encola trabajos: el documento lleva folio
	 * placeholder «SIN GUARDAR» y la marca «Vista previa (sin guardar)».
	 */
	@PostMapping("/vista-previa-ticket")
	public String vistaPreviaTicket(@ModelAttribute("form") FormularioOrden form,
			@RequestParam(name = "folio", required = false) String folio,
			Authentication autenticacion, Model modelo) {
		Usuario actor = actor(autenticacion);
		NotaBotones.Nota nota = nota().dePosteado(form.getLineas());
		Cliente cliente = clienteDe(form.getClienteId());
		// Causa raíz del renglón ausente en la vista previa: el documento
		// solo leía el domicilioKm oculto (fijado al pulsar «Agregar
		// domicilio»); con los km tecleados en el panel pero aún sin
		// agregar, domicilioCentavos nacía en 0 y el renglón desaparecía
		// aunque el panel ya mostraba el costo. Se aceptan también los km
		// tecleados del panel.
		Long domicilioMetros = metrosSeguros(form.getDomicilioKm());
		if (domicilioMetros == null) {
			domicilioMetros = metrosSeguros(form.getKm());
		}
		if (domicilioMetros != null && avisoClienteDomicilio(cliente) != null) {
			domicilioMetros = null;
		}
		// Pago capturado ahora: la vista previa refleja promo/anticipo/saldo
		// sin persistir nada (Fase 2).
		PagoSolicitado pago = pagoDesdeFormulario(form, new LinkedHashMap<>()).pago();
		// En edición la vista previa conserva promo y anticipo previos
		// (MEDIUM-1): mismo criterio que el guardado.
		Orden ordenPrevia = null;
		if (folio != null && !folio.isBlank()) {
			try {
				ordenPrevia = ordenes.porFolio(folio, actor);
			}
			catch (NoEncontradoException ex) {
				ordenPrevia = null;
			}
		}
		long anticipoPrevio = ordenPrevia == null ? 0 : ordenPrevia.anticipo().centavos();
		OrdenCalculada calculada = null;
		if (!nota.lineas().isEmpty()) {
			try {
				calculada = ordenes.previsualizar(nota.lineas(), domicilioMetros,
						modoDe(form.getDomicilioModo()), pago, anticipoPrevio,
						ordenPrevia == null ? null : ordenPrevia.promocionId(),
						ordenPrevia == null ? 0 : ordenPrevia.ahorro().centavos());
			}
			catch (ReglaNegocioException | NoEncontradoException ex) {
				calculada = null;
			}
		}
		TicketDoc documento = documentoVistaPrevia(form, folio, actor, cliente, nota,
				calculada, pago, anticipoPrevio, modelo);
		String svgBarcode = barcodeSvg(documento.folio());
		List<CopiaVista> copias = java.util.Arrays.stream(TicketCopy.values())
			.map(copia -> new CopiaVista(copia.etiqueta(), renderizador.texto(documento, copia),
					svgBarcode))
			.toList();
		modelo.addAttribute("copiasVistaPrevia", copias);
		return "fragments/orden :: vistaPreviaTicket";
	}

	/** Documento de vista previa: folio placeholder, cero persistencia. */
	private TicketDoc documentoVistaPrevia(FormularioOrden form, String folio, Usuario actor,
			Cliente cliente, NotaBotones.Nota nota, OrdenCalculada calculada,
			PagoSolicitado pago, long anticipoPrevioCentavos, Model modelo) {
		ZoneId zona = (ZoneId) modelo.getAttribute("zona");
		var ahora = reloj.ahora().atZone(zona);
		DateTimeFormatter fFecha = DateTimeFormatter.ofPattern("dd/MM/yyyy");
		DateTimeFormatter fHora = DateTimeFormatter.ofPattern("HH:mm");
		DatosNegocio datos = (DatosNegocio) modelo.getAttribute("negocio");
		Set<Integer> porPesar = nota().porPesar(nota);
		List<TicketDoc.Linea> lineas = new ArrayList<>();
		for (int i = 0; i < nota.lineas().size(); i++) {
			LineaSolicitada linea = nota.lineas().get(i);
			boolean esPorPesar = porPesar.contains(nota.activas().get(i));
			String cantidad;
			String subtotal;
			if (esPorPesar) {
				cantidad = "Por pesar";
				subtotal = "Por pesar";
			}
			else if (calculada != null) {
				LineaCalculada calculadaLinea = calculada.lineas().get(i);
				cantidad = calculadaLinea.pesoFacturable().gramos() > 0
						? FORMATO.kilogramos(calculadaLinea.pesoFacturable().gramos())
						: (linea.cantidad() > 0 ? "× " + linea.cantidad() : null);
				subtotal = FORMATO.pesos(calculadaLinea.subtotal().centavos());
			}
			else {
				cantidad = linea.cantidad() > 0 ? "× " + linea.cantidad() : null;
				subtotal = "—";
			}
			lineas.add(new TicketDoc.Linea(linea.descripcion(), cantidad, subtotal));
		}
		String estado = "Recibida";
		if (folio != null && !folio.isBlank()) {
			try {
				estado = ordenes.porFolio(folio, actor).estado().etiqueta();
			}
			catch (NoEncontradoException ex) {
				estado = "Recibida";
			}
		}
		String entrega = null;
		try {
			entrega = form.getFechaEntrega() == null || form.getFechaEntrega().isBlank()
					? null : fFecha.format(LocalDate.parse(form.getFechaEntrega()));
		}
		catch (DateTimeParseException ex) {
			entrega = null;
		}
		long restanteVista = calculada == null ? 0
				: Math.max(0, calculada.total().centavos() - anticipoPrevioCentavos);
		long aplicadoNuevoVista = pago == null ? 0
				: pago.metodo() == MetodoPago.EFECTIVO
						? Math.min(pago.recibido() == null ? 0 : pago.recibido().centavos(),
								restanteVista)
						: restanteVista;
		long anticipoVista = anticipoPrevioCentavos + aplicadoNuevoVista;
		long saldoVista = calculada == null ? 0
				: Math.max(0, calculada.total().centavos() - anticipoVista);
		return new TicketDoc("SIN GUARDAR", fFecha.format(ahora), fHora.format(ahora), entrega,
				new TicketDoc.Negocio(datos.nombre(), datos.direccion(), datos.telefono(),
						datos.lema()),
				cliente == null ? "Sin cliente" : cliente.nombre(),
				cliente == null ? "" : cliente.telefono(),
				cliente == null ? "" : cliente.direccion(), actor.nombre(), estado, lineas,
				calculada == null ? "—" : FORMATO.pesos(calculada.total().centavos()),
				calculada == null ? "—" : FORMATO.pesos(calculada.iva().centavos()),
				calculada == null ? 0 : calculada.domicilio().centavos(), "", planchadoVista(nota),
				"Vista previa (sin guardar)", 0, anticipoVista, saldoVista,
				calculada == null ? 0 : calculada.ahorro().centavos());
	}

	/** Piezas de planchado de la nota actual, para la copia CONTROL. */
	private TicketDoc.Planchado planchadoVista(NotaBotones.Nota nota) {
		int normal = 0;
		int grande = 0;
		int especial = 0;
		for (LineaSolicitada linea : nota.lineas()) {
			Servicio servicio = catalogo.porId(linea.servicioId()).orElse(null);
			if (servicio == null) {
				continue;
			}
			if ("PLANCHADO_ESPECIAL".equals(servicio.codigo())) {
				especial += linea.cantidad();
			}
			else if ("PLANCHADO".equals(servicio.codigo())) {
				String variante = linea.varianteId() == null ? ""
						: servicio.variantes().stream()
							.filter(v -> v.id() == linea.varianteId())
							.map(v -> v.nombre()).findFirst().orElse("");
				if ("Grande".equals(variante)) {
					grande += linea.cantidad();
				}
				else if ("Extra-grande".equals(variante)) {
					especial += linea.cantidad();
				}
				else {
					normal += linea.cantidad();
				}
			}
		}
		return new TicketDoc.Planchado(normal, grande, especial);
	}

	/**
	 * RECIBIDA → EN_PROCESO (operador y administrador, §9). Desde la lista
	 * (Tanda B, {@code volver=lista}) regresa a la lista con el aviso de
	 * éxito o el error de dominio visible por flash, sin romperla; desde
	 * el detalle conserva el redirect con {@code ?aviso=procesada}.
	 */
	@PostMapping("/{folio}/procesar")
	public String pasarAProcesada(@PathVariable String folio,
			@RequestParam(name = "volver", required = false) String volver,
			Authentication autenticacion, RedirectAttributes redirect) {
		boolean aLista = "lista".equals(volver);
		try {
			ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, actor(autenticacion));
		}
		catch (ReglaNegocioException ex) {
			if (!aLista) {
				throw ex;
			}
			redirect.addFlashAttribute("errorLista", ex.getMessage());
			return "redirect:/ordenes";
		}
		if (aLista) {
			redirect.addFlashAttribute("avisoLista",
					"La orden " + folio + " pasó a En proceso.");
			return "redirect:/ordenes";
		}
		return "redirect:/ordenes/" + folio + "?aviso=procesada";
	}

	/**
	 * Entregar una orden LISTA (Fase 2, ADR-061): bloquea con alerta si el
	 * saldo pendiente es mayor que cero (mostrando el monto y el registro
	 * de pago en la misma pantalla); con saldo cero pide confirmación y
	 * transita a ENTREGADA auditada por el servicio.
	 */
	@PostMapping("/{folio}/entregar")
	public String entregar(@PathVariable String folio,
			@RequestParam(name = "confirmar", required = false) String confirmar,
			Authentication autenticacion, Model modelo, HttpServletResponse respuesta) {
		Usuario actor = actor(autenticacion);
		// ADR-062: al intentar entregar se persiste primero el cargo de
		// almacenamiento vigente y luego se bloquea con el saldo ya actualizado.
		ordenes.persistirCargoAlmacenamiento(folio, actor);
		Orden orden = ordenes.porFolio(folio, actor);
		if (orden.saldo().centavos() > 0) {
			respuesta.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
			detalle(folio, null, null, autenticacion, modelo);
			// L2: es un bloqueo, no un éxito — va como error (aviso-error),
			// nunca por el fragmento verde de `aviso`.
			modelo.addAttribute("avisoError", "Esta nota tiene un saldo pendiente de "
					+ FORMATO.pesos(orden.saldo().centavos())
					+ ". Regístrelo antes de entregar.");
			return "ordenes/detalle";
		}
		if (!"true".equals(confirmar)) {
			detalle(folio, null, null, autenticacion, modelo);
			modelo.addAttribute("confirmarEntrega", true);
			return "ordenes/detalle";
		}
		ordenes.cambiarEstado(folio, EstadoOrden.ENTREGADA, null, actor);
		return "redirect:/ordenes/" + folio + "?aviso=entregada";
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

	/**
	 * Reimpresión completa (Tanda B): una acción crea las reimpresiones
	 * elegibles, las audita y avisa el resultado en el detalle; sin
	 * elegibles no crea trabajos.
	 */
	// ------------------------------------------- actualizar estado (ADR-062)

	/**
	 * Pantalla de escaneo: el campo de folio tiene autofocus (el escáner
	 * actúa como teclado y Enter busca); con folio muestra la tarjeta con
	 * cada servicio, su estado y el botón de avance. Sin JS el form envía
	 * por POST a {@code /actualizar-estado/buscar} y repinta la tarjeta.
	 */
	@GetMapping("/actualizar-estado")
	public String actualizarEstado(
			@RequestParam(name = "folio", required = false) String folio,
			Authentication autenticacion, Model modelo) {
		modelo.addAttribute("folioBuscado", folio == null ? "" : folio);
		if (folio != null && !folio.isBlank()) {
			try {
				Orden orden = ordenes.porFolio(folio, actor(autenticacion));
				modelo.addAttribute("ordenEscaneo", orden);
				modelo.addAttribute("clienteEscaneo", clienteDe(orden.clienteId()));
			}
			catch (NoEncontradoException ex) {
				modelo.addAttribute("errorBusqueda",
						"No se encontró una orden con el folio «" + recortar(folio) + "».");
			}
		}
		return "ordenes/actualizar-estado";
	}

	/** Búsqueda por folio tecleado/escaneado (POST sin JS): repinta la tarjeta. */
	@PostMapping("/actualizar-estado/buscar")
	public String buscarParaEscaneo(
			@RequestParam(name = "folio", required = false) String folio,
			Authentication autenticacion, Model modelo) {
		return actualizarEstado(folio, autenticacion, modelo);
	}

	/** Avanza un servicio un paso (POST CSRF desde la tarjeta de escaneo). */
	@PostMapping("/{folio}/items/{linea}/avanzar")
	public String avanzarItemEscaneo(@PathVariable String folio,
			@PathVariable int linea, Authentication autenticacion,
			RedirectAttributes redirect) {
		try {
			ordenes.avanzarItem(folio, linea, actor(autenticacion));
		}
		catch (ReglaNegocioException ex) {
			redirect.addFlashAttribute("errorEscaneo", ex.getMessage());
		}
		return "redirect:/ordenes/actualizar-estado?folio=" + folio;
	}

	/** Avanza todos los servicios un paso cuando la secuencia es segura. */
	@PostMapping("/{folio}/items/avanzar-todos")
	public String avanzarTodosEscaneo(@PathVariable String folio,
			Authentication autenticacion, RedirectAttributes redirect) {
		try {
			ordenes.avanzarTodos(folio, actor(autenticacion));
		}
		catch (ReglaNegocioException ex) {
			redirect.addFlashAttribute("errorEscaneo", ex.getMessage());
		}
		return "redirect:/ordenes/actualizar-estado?folio=" + folio;
	}

	/** Cancela el cargo de almacenamiento (solo Administrador, ADR-062). */
	@PostMapping("/{folio}/almacenamiento/cancelar")
	public String cancelarAlmacenamiento(@PathVariable String folio,
			Authentication autenticacion) {
		ordenes.cancelarAlmacenamiento(folio, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=almacenamientoCancelado";
	}

	/**
	 * Registrar pago posterior sobre el saldo (Fase 2, ADR-060): mismas
	 * validaciones que en la captura; el servicio rechaza montos mayores
	 * que el saldo y audita {@code PAGO_REGISTRADO}.
	 */
	@PostMapping("/{folio}/pagos")
	public String registrarPago(@PathVariable String folio,
			@RequestParam(name = "pagoMetodo", required = false) String pagoMetodo,
			@RequestParam(name = "pagoRecibido", required = false) String pagoRecibido,
			Authentication autenticacion) {
		MetodoPago metodo;
		try {
			metodo = MetodoPago.valueOf(recortar(pagoMetodo));
		}
		catch (IllegalArgumentException | NullPointerException ex) {
			throw new ReglaNegocioException("Elija el método de pago.");
		}
		// En efectivo es el recibido; en tarjeta/transferencia, el monto a
		// aplicar (≤ saldo, lo valida el servicio).
		Captura.Resultado capturado = Captura.aCentavos(recortar(pagoRecibido));
		if (capturado.fallo() != Captura.Fallo.NINGUNO || capturado.valor() <= 0) {
			throw new ReglaNegocioException(mensajeCapturaDinero(capturado,
					metodo == MetodoPago.EFECTIVO ? "Escriba el monto recibido en efectivo."
							: "Escriba el monto a aplicar."));
		}
		PagoSolicitado pago = new PagoSolicitado(metodo, new Dinero(capturado.valor()));
		ordenes.registrarPago(folio, pago, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=pagoRegistrado";
	}

	@PostMapping("/{folio}/tickets/reimprimir-todos")
	public String reimprimirTodos(@PathVariable String folio,
			Authentication autenticacion) {
		int reimpresas = ordenes.reimprimirTickets(folio, actor(autenticacion));
		return "redirect:/ordenes/" + folio + "?aviso=reimpresionTotal&n=" + reimpresas;
	}

	// ------------------------------------------------------------ apoyo

	/** La nota, armada con el catálogo de esta petición. */
	private NotaBotones nota() {
		return new NotaBotones(catalogo.todos());
	}

	/** Los botones, derivados del catálogo vendible de esta petición. */
	private MenuBotones menu() {
		return new MenuBotones(catalogo.todos());
	}

	/**
	 * Pinta la nota con sus importes, los extras de los botones y el panel de
	 * domicilio. Si las líneas activas no se pueden calcular —por ejemplo, un
	 * precio que cambió— se pintan sin importe y el motivo queda en el
	 * resumen de la nota.
	 */
	private void pintar(Model modelo, FormularioOrden form, NotaBotones.Nota nota,
			Map<String, String> errores, String fechaEntrega, boolean diaEditable,
			String errorDomicilio, boolean repintarPanel, Long promocionPersistidaId,
			long ahorroPersistidoCentavos, long anticipoPrevioCentavos) {
		// Copia mutable: los errores llegan como Map.of() desde el GET y aquí
		// puede sumarse el motivo de la vista previa.
		Map<String, String> pintados = new LinkedHashMap<>(errores);
		NotaBotones botones = nota();
		List<Dinero> importes = new ArrayList<>(
				Collections.nCopies(nota.filas().size(), (Dinero) null));
		Dinero total = Dinero.CERO;
		Dinero iva = Dinero.CERO;
		Map<Integer, String> avisos = new LinkedHashMap<>();
		String bannerTramo = botones.bannerTramo(List.of());
		Long domicilioMetros = metrosSeguros(form.getDomicilioKm());
		// ADR-058: sin los datos completos del cliente no hay cargo que
		// mostrar ni que sumar al total; el panel pide los datos primero.
		if (domicilioMetros != null
				&& avisoClienteDomicilio(clienteDe(form.getClienteId())) != null) {
			domicilioMetros = null;
		}
		// Pago capturado ahora (Fase 2): la vista previa lo acepta y el
		// total ya refleja la promoción si el pago anticipado la cubre. El
		// navegador nunca manda el total final: lo calcula el servidor.
		PagosParseados pagoParseado = pagoDesdeFormulario(form, pintados);
		PagoSolicitado pago = pagoParseado.pago();
		Dinero ahorroPromo = Dinero.CERO;
		if (!nota.lineas().isEmpty()) {
			try {
				OrdenCalculada calculada = ordenes.previsualizar(nota.lineas(),
						domicilioMetros, modoDe(form.getDomicilioModo()), pago,
						anticipoPrevioCentavos, promocionPersistidaId, ahorroPersistidoCentavos);
				for (int i = 0; i < nota.activas().size(); i++) {
					importes.set(nota.activas().get(i),
							calculada.lineas().get(i).subtotal());
				}
				total = calculada.total();
				iva = calculada.iva();
				ahorroPromo = calculada.ahorro();
				avisos = botones.avisos(nota, calculada);
				bannerTramo = botones.bannerTramo(nota.lineas());
			}
			catch (ReglaNegocioException | NoEncontradoException ex) {
				pintados.putIfAbsent("lineas", ex.getMessage());
			}
		}
		// Aplicado de la vista previa (espejo del servidor): efectivo =
		// min(recibido, resto); tarjeta/transferencia = el resto (pago total).
		long restante = Math.max(0, total.centavos() - anticipoPrevioCentavos);
		long aplicadoNuevo = pago == null ? 0
				: pago.metodo() == MetodoPago.EFECTIVO
						? Math.min(pagoParseado.recibido() == null ? 0
								: pagoParseado.recibido().centavos(), restante)
						: restante;
		Dinero cambioVista = null;
		if (pago != null && pago.metodo() == MetodoPago.EFECTIVO
				&& pagoParseado.recibido() != null && aplicadoNuevo > 0) {
			cambioVista = pagoParseado.recibido().menos(new Dinero(aplicadoNuevo));
		}
		modelo.addAttribute("pagoSolicitado", pago);
		modelo.addAttribute("pagoMontoCentavos", aplicadoNuevo);
		modelo.addAttribute("anticipoVista",
				new Dinero(anticipoPrevioCentavos + aplicadoNuevo));
		modelo.addAttribute("ahorroPromo", ahorroPromo);
		modelo.addAttribute("cambioVista", cambioVista);
		modelo.addAttribute("saldoVista", new Dinero(
				Math.max(0, total.centavos() - anticipoPrevioCentavos - aplicadoNuevo)));
		modelo.addAttribute("anticipoPrevio", new Dinero(anticipoPrevioCentavos));
		modelo.addAttribute("filas", nota.filas());
		modelo.addAttribute("importes", importes);
		modelo.addAttribute("porPesar", botones.porPesar(nota));
		modelo.addAttribute("etiquetas", nota.etiquetas());
		modelo.addAttribute("avisos", avisos);
		modelo.addAttribute("bannerTramo", bannerTramo);
		modelo.addAttribute("total", total);
		modelo.addAttribute("iva", iva);
		modelo.addAttribute("errores", pintados);
		modelo.addAttribute("form", form);
		modelo.addAttribute("cliente", clienteDe(form.getClienteId()));
		modelo.addAttribute("fechaEntrega", fechaEntrega == null ? "" : fechaEntrega);
		modelo.addAttribute("dia", diaDe(fechaEntrega));
		// Base de las casillas (ADR-057): hoy en la zona del negocio, con el
		// mismo reloj que valida el servidor, y el id del express que decide
		// si hoy está permitido.
		modelo.addAttribute("hoyEntrega", ordenes.hoy().toString());
		modelo.addAttribute("servicioExpress", servicioExpress());
		modelo.addAttribute("diaEditable", diaEditable);
		modelo.addAttribute("menu", menu().grupos());
		modelo.addAttribute("domicilioDisponible", domicilioVendible());
		modelo.addAttribute("oob", repintarPanel);
		// La nota se repinta contra sí misma; el folio viaja como oculto.
		modelo.addAttribute("vistaPrevia", "/ordenes/vista-previa");
		atributosDePanel(modelo, form, errorDomicilio, repintarPanel);
	}

	/** Los atributos del panel de domicilio (ADR-055, ADR-056 y ADR-058). */
	private void atributosDePanel(Model modelo, FormularioOrden form, String errorDomicilio,
			boolean abierto) {
		Long metros = metrosSeguros(form.getDomicilioKm());
		ModoDomicilio modo = modoDe(form.getDomicilioModo());
		Cliente cliente = clienteDe(form.getClienteId());
		// ADR-058: sin cliente el panel avisa; con datos incompletos muestra
		// los campos para completarlos ahí mismo y no calcula costo.
		String aviso = avisoClienteDomicilio(cliente);
		// El panel siempre muestra los datos del cliente ya elegido
		// (precargados) para poder corregirlos sin salir a Clientes.
		modelo.addAttribute("cliente", cliente);
		modelo.addAttribute("domicilioKm", recortar(form.getDomicilioKm()));
		modelo.addAttribute("domicilioAdjunto", metros != null);
		modelo.addAttribute("domicilioModo", modo.name());
		modelo.addAttribute("domicilioSinCliente", cliente == null);
		modelo.addAttribute("datosClientePendientes",
				cliente != null && !cliente.listoParaDomicilio());
		modelo.addAttribute("datoClienteDireccion",
				cliente == null ? "" : recortar(cliente.direccion()));
		modelo.addAttribute("datoClienteTelefono",
				cliente == null ? "" : recortar(cliente.telefono()));
		modelo.addAttribute("erroresDatosCliente", Map.of());
		modelo.addAttribute("coincidenciasDatosCliente", List.of());
		modelo.addAttribute("datosClientePorConfirmar", false);
		String monto = "—";
		if (metros != null && aviso == null) {
			CalculadoraDomicilio.Resultado resultado = ordenes.domicilioPrevisualizado(metros,
					modo);
			monto = FORMATO.pesos(resultado.costoCentavos())
					+ (resultado.minimoAplicado() ? " (mínimo)" : "");
		}
		// El panel muestra «Costo a cobrar: …» solo cuando hay costo real;
		// con el aviso del cliente no hay nada que cobrar aún (ADR-058).
		modelo.addAttribute("costoAdjunto",
				aviso == null ? "Costo a cobrar: " + monto : null);
		modelo.addAttribute("domicilioImporte", monto);
		modelo.addAttribute("costoDomicilio", textoCosto(form));
		modelo.addAttribute("errorDomicilio", errorDomicilio);
		modelo.addAttribute("km", recortar(form.getKm()));
		modelo.addAttribute("panelDomicilio", metros != null || errorDomicilio != null || abierto);
	}

	/**
	 * El aviso del panel cuando el domicilio todavía no puede calcularse
	 * (ADR-058): primero el cliente, después sus datos. {@code null} = el
	 * cliente está listo y el costo se calcula como siempre.
	 */
	private static String avisoClienteDomicilio(Cliente cliente) {
		if (cliente == null) {
			return "Elija un cliente para calcular el domicilio.";
		}
		if (!cliente.listoParaDomicilio()) {
			return "Complete los datos del cliente (domicilio y teléfono de 10 dígitos) "
					+ "para calcular el costo.";
		}
		return null;
	}

	/**
	 * «Costo a cobrar: $X» para los km del panel, con «(mínimo)» cuando
	 * aplica; el motivo si los km no son válidos (ADR-055). Sin km, un guion.
	 * El modo define el factor (ADR-056). Sin cliente —o con datos
	 * incompletos— devuelve el aviso en vez del costo (ADR-058).
	 */
	private String textoCosto(FormularioOrden form) {
		String aviso = avisoClienteDomicilio(clienteDe(form.getClienteId()));
		return aviso == null ? textoCosto(form.getKm(), modoDe(form.getDomicilioModo())) : aviso;
	}

	/**
	 * «Costo a cobrar: $X» para unos km ya validados (ADR-055 y ADR-056).
	 */
	private String textoCosto(String km, ModoDomicilio modo) {
		Long metros;
		try {
			metros = metrosDe(km);
		}
		catch (ReglaNegocioException ex) {
			return ex.getMessage();
		}
		if (metros == null) {
			return "Costo a cobrar: —";
		}
		CalculadoraDomicilio.Resultado resultado = ordenes.domicilioPrevisualizado(metros, modo);
		return "Costo a cobrar: " + FORMATO.pesos(resultado.costoCentavos())
				+ (resultado.minimoAplicado() ? " (mínimo)" : "");
	}

	/**
	 * Modo de entrega del formulario: vacío o desconocido = recoger y entregar
	 * (ADR-056); el panel solo envía {@code COMPLETO} o {@code SOLO_ENTREGA}.
	 */
	private static ModoDomicilio modoDe(String valor) {
		return "SOLO_ENTREGA".equals(valor) ? ModoDomicilio.SOLO_ENTREGA
				: ModoDomicilio.COMPLETO;
	}

	/** La acción del panel de domicilio sobre el valor adjunto (ADR-055). */
	private static void aplicarDomicilio(FormularioOrden form, String accion) {
		switch (accion) {
			case "agregar", "actualizar" -> {
				if (recortar(form.getKm()).isEmpty()) {
					throw new ReglaNegocioException("Escriba los kilómetros de ida.");
				}
				metrosDe(form.getKm());
				form.setDomicilioKm(recortar(form.getKm()));
			}
			case "quitar" -> form.setDomicilioKm("");
			default -> throw new ReglaNegocioException("Acción de domicilio no reconocida.");
		}
	}

	/** Quita la fila de la nota; sin confirmación (ADR-055). */
	private static void quitarFila(FormularioOrden form, int indice,
			Map<String, String> errores) {
		if (indice < 0 || indice >= form.getLineas().size()) {
			errores.put("lineas", "La línea a quitar no existe.");
			return;
		}
		form.getLineas().remove(indice);
	}

	/**
	 * Agrega una fila a la nota con lo que mandó el botón o el panel. Los
	 * campos vacíos quedan {@code null} y la conversión de la nota —con sus
	 * errores junto a la celda— es la que decide si produce línea. Piezas,
	 * tamaños y planchado repetidos <strong>suman</strong> en la misma fila;
	 * el precio variable y el kilo nunca se unen: cada Agregar es una línea
	 * aparte (ADR-055). El secado puede agregarse marcado «Aún no lo peso»
	 * (ADR-056).
	 */
	private String agregarFila(FormularioOrden form, String agregar, String variante,
			String peso, String cargas, String cantidad, String concepto, String costo,
			boolean pendiente, Map<String, String> errores) {
		Long servicioId = enteroLargo(agregar);
		if (servicioId == null) {
			errores.put("lineas", "Servicio no encontrado.");
			return null;
		}
		Servicio servicio = catalogo.porId(servicioId).orElse(null);
		if (servicio == null || !servicio.vendible()) {
			errores.put("lineas", "Servicio no encontrado.");
			return null;
		}
		Long varianteId = enteroLargo(variante);
		String nombreAnuncio = nombreParaAnuncio(servicio, varianteId, concepto);
		if (servicio.tipo() != TipoCalculo.PRECIO_VARIABLE
				&& servicio.tipo() != TipoCalculo.POR_KG
				&& sumarEnExistente(form, servicioId, varianteId)) {
			return nombreAnuncio;
		}
		FormularioLinea fila = new FormularioLinea();
		fila.setServicioId(String.valueOf(servicioId));
		fila.setVarianteId(varianteId == null ? null : String.valueOf(varianteId));
		fila.setPesoGramos(texto(peso));
		fila.setCargas(texto(cargas));
		fila.setCantidad(cantidad == null || cantidad.isBlank() ? "1" : cantidad.trim());
		fila.setMontoCentavos(texto(costo));
		fila.setDescripcion(texto(concepto));
		fila.setPendiente(pendiente);
		form.getLineas().add(fila);
		return nombreAnuncio;
	}

	/**
	 * Cómo se nombra lo agregado en el anuncio para lector de pantalla
	 * (Fase 1.1): por kilo es «otra carga de lavado»; con variante manda el
	 * nombre de la variante («Tenis»); en precio variable, el concepto.
	 */
	private static String nombreParaAnuncio(Servicio servicio, Long varianteId,
			String concepto) {
		if (servicio.tipo() == TipoCalculo.POR_KG) {
			return "otra carga de " + servicio.nombre().toLowerCase(Locale.ROOT);
		}
		if (varianteId != null) {
			// «Único» es el nombre genérico de la variante sola: ahí manda
			// el servicio («Se agregó Tenis»); los demás nombres de
			// variante sí se anuncian tal cual.
			return servicio.variantes().stream()
				.filter(variante -> variante.id() == varianteId)
				.map(variante -> variante.nombre())
				.filter(nombre -> !"Único".equalsIgnoreCase(nombre))
				.findFirst()
				.orElseGet(() -> servicio.nombre());
		}
		return concepto == null || concepto.isBlank() ? servicio.nombre() : concepto.trim();
	}

	/** Suma +1 a la fila existente de ese servicio y variante, si la hay. */
	private static boolean sumarEnExistente(FormularioOrden form, long servicioId,
			Long varianteId) {
		for (FormularioLinea existente : form.getLineas()) {
			Long sid = enteroLargo(existente.getServicioId());
			Long vid = enteroLargo(existente.getVarianteId());
			if (sid != null && sid == servicioId && Objects.equals(vid, varianteId)) {
				int actual = entero(existente.getCantidad());
				existente.setCantidad(String.valueOf(actual + 1));
				return true;
			}
		}
		return false;
	}

	/** Km capturados → metros, con máximo 3 decimales (plan §5.1.3). */
	private static Long metrosDe(String km) {
		Captura.Resultado capturado = Captura.aGramos(km);
		if (capturado.sinDato()) {
			return null;
		}
		if (capturado.fallo() != Captura.Fallo.NINGUNO || capturado.valor() <= 0) {
			throw new ReglaNegocioException(
					"Los kilómetros deben ser un número positivo con hasta 3 decimales.");
		}
		return capturado.valor();
	}

	/** Como {@link #metrosDe}, pero sin rechazar: para repintar la nota. */
	private static Long metrosSeguros(String km) {
		try {
			return metrosDe(km);
		}
		catch (ReglaNegocioException ex) {
			return null;
		}
	}

	/** ¿El servicio de domicilio está vendible tras la migración V9? (ADR-055) */
	private boolean domicilioVendible() {
		return catalogo.vendibles()
			.stream()
			.anyMatch(servicio -> servicio.tipo() == TipoCalculo.DOMICILIO_KM);
	}

	/** La orden como formulario de edición: cliente, fecha y domicilio. */
	private static FormularioOrden formularioDe(Orden orden) {
		FormularioOrden form = new FormularioOrden();
		form.setClienteId(orden.clienteId());
		form.setFechaEntrega(orden.fechaEntregaEstimada() == null ? ""
				: orden.fechaEntregaEstimada().toString());
		if (orden.domicilioMetros() != null) {
			form.setDomicilioKm(FORMATO.kilos(orden.domicilioMetros()));
			// El modo guardado en el snapshot (ADR-056): si la orden no lo
			// trae —creadas antes de los modos— se asume recoger y entregar.
			form.setDomicilioModo(modoGuardado(orden.domicilioDetalle()));
		}
		return form;
	}

	/** El modo del snapshot {@code domicilio_detalle}; sin dato, COMPLETO. */
	private static String modoGuardado(String detalle) {
		if (detalle == null || !detalle.contains("\"modo\"")) {
			return ModoDomicilio.COMPLETO.name();
		}
		return detalle.contains(ModoDomicilio.SOLO_ENTREGA.name())
				? ModoDomicilio.SOLO_ENTREGA.name()
				: ModoDomicilio.COMPLETO.name();
	}

	/** La fecha de la orden en texto ISO, para repintar el día elegido. */
	private static String fechaDe(Orden orden) {
		return orden.fechaEntregaEstimada() == null ? ""
				: orden.fechaEntregaEstimada().toString();
	}

	private String fechaEntregaDe(String folio, Usuario actor) {
		return fechaDe(ordenes.porFolio(folio, actor));
	}

	/** Fecha de entrega del formulario; vacío = sin fecha (dominio: null). */
	private static LocalDate fechaDe(String texto, Map<String, String> errores) {
		if (texto == null || texto.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(texto);
		}
		catch (DateTimeParseException ex) {
			errores.put("fechaEntrega", "La fecha de entrega no es válida.");
			return null;
		}
	}

	/**
	 * Dónde pintar el rechazo de una regla (ADR-057): el de la fecha de
	 * entrega va junto a su campo; los demás siguen en el resumen de la nota.
	 */
	private static String claveDe(ReglaNegocioException regla) {
		return OrdenService.ENTREGA_HOY_SIN_EXPRESS.equals(regla.getMessage())
				? "fechaEntrega" : "lineas";
	}

	/**
	 * Id del lavado express del catálogo para la regla de entrega hoy
	 * (ADR-057); {@code null} si el servicio ya no existe, en cuyo caso la
	 * casilla siempre salta a la próxima semana.
	 */
	private Long servicioExpress() {
		return catalogo.todos()
			.stream()
			.filter(servicio -> OrdenService.CODIGO_EXPRESS.equals(servicio.codigo()))
			.map(Servicio::id)
			.findFirst()
			.orElse(null);
	}

	/** Día de la semana que marca la casilla (1 = lunes … 7 = domingo). */
	private static Integer diaDe(String fecha) {
		if (fecha == null || fecha.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(fecha).getDayOfWeek().getValue();
		}
		catch (DateTimeParseException ex) {
			return null;
		}
	}

	/**
	 * Los tickets de la orden, una fila por copia: estado del original, del
	 * último trabajo, cuántas reimpresiones lleva y si admite reimprimir —
	 * solo cuando el último trabajo quedó {@code IMPRESO} o {@code FALLIDO}
	 * (spec §11.4). Sin trabajos (por ejemplo, costura pendiente) no hay
	 * filas y la sección no se muestra.
	 */
	private List<TicketVista> vistasDeTickets(List<TrabajoImpresion> trabajos) {
		Map<TicketCopy, TrabajoImpresion> originales = new EnumMap<>(TicketCopy.class);
		Map<TicketCopy, TrabajoImpresion> ultimos = new EnumMap<>(TicketCopy.class);
		Map<TicketCopy, Integer> reimpresiones = new EnumMap<>(TicketCopy.class);
		for (TrabajoImpresion trabajo : trabajos) {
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
			case "noEditable" -> "Solo se pueden modificar las órdenes en estado Recibida "
					+ "o en proceso.";
			case "procesada" -> "La orden pasó a En proceso.";
			case "lista" -> "La orden cambió a Lista.";
			case "reproceso" -> "La orden volvió a En proceso.";
			case "cancelada" -> "La orden fue cancelada.";
			case "reimpresion" -> "La reimpresión se envió a la impresora.";
			case "pagoRegistrado" -> "Se registró el pago.";
			case "almacenamientoCancelado" -> "Se canceló el cargo de almacenamiento.";
			case "entregada" -> "La orden se entregó correctamente.";
			default -> null;
		};
	}

	private static String texto(String valor) {
		return valor == null ? "" : valor.trim();
	}

	/** Identificador numérico del envío; vacío o ilegible = sin identificar. */
	private static Long enteroLargo(String valor) {
		String limpio = texto(valor);
		if (limpio.isEmpty()) {
			return null;
		}
		try {
			return Long.parseLong(limpio);
		}
		catch (NumberFormatException ex) {
			return null;
		}
	}

	/** Cantidad entera del envío; vacío, ilegible o fuera de rango = cero. */
	private static int entero(String valor) {
		Long numero = enteroLargo(valor);
		if (numero == null || numero > Integer.MAX_VALUE || numero < Integer.MIN_VALUE) {
			return 0;
		}
		return numero.intValue();
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	/** Mensaje de captura de dinero (`$`) por tipo de fallo. */
	private static String mensajeCapturaDinero(Captura.Resultado capturado, String vacio) {
		return switch (capturado.fallo()) {
			case SIN_DATO -> vacio;
			case NO_NUMERICO -> "El monto debe ser un número.";
			case DECIMALES -> "El monto admite como máximo 2 decimales.";
			case NEGATIVO -> "El monto no puede ser negativo.";
			case RANGO -> "El monto está fuera de rango.";
			case NINGUNO -> vacio;
		};
	}

	/**
	 * Lee el pago capturado del formulario (Fase 2) dejando los errores
	 * junto a su campo en {@code errores}. Sin monto (vacío/0) devuelve
	 * {@code null} = sin pago; con monto inválido devuelve {@code null}
	 * para la vista previa pero el mensaje queda en el mapa.
	 */
	private PagosParseados pagoDesdeFormulario(FormularioOrden form,
			Map<String, String> errores) {
		MetodoPago metodo;
		String metTxt = recortar(form.getPagoMetodo());
		if (metTxt.isEmpty()) {
			metodo = MetodoPago.EFECTIVO;
		}
		else {
			try {
				metodo = MetodoPago.valueOf(metTxt);
			}
			catch (IllegalArgumentException ex) {
				errores.put("pagoMetodo", "Elija el método de pago.");
				return new PagosParseados(null, null);
			}
		}
		if (metodo != MetodoPago.EFECTIVO) {
			// Tarjeta/transferencia en captura: pago total (lo fija el servidor).
			return new PagosParseados(new PagoSolicitado(metodo, null), null);
		}
		String recTxt = recortar(form.getPagoRecibido());
		if (recTxt.isEmpty()) {
			return new PagosParseados(null, null);
		}
		Captura.Resultado capturado = Captura.aCentavos(recTxt);
		if (capturado.fallo() != Captura.Fallo.NINGUNO) {
			errores.put("pagoRecibido",
					mensajeCapturaDinero(capturado, "Escriba el monto recibido."));
			return new PagosParseados(null, null);
		}
		if (capturado.valor() <= 0) {
			return new PagosParseados(null, null);
		}
		Dinero recibido = new Dinero(capturado.valor());
		return new PagosParseados(new PagoSolicitado(metodo, recibido), recibido);
	}

	/** Resultado de leer el pago del formulario: la intención y lo recibido. */
	private record PagosParseados(PagoSolicitado pago, Dinero recibido) {
	}

	/** Ajusta el saldo mostrado con el anticipo previo (edición). */
	private void ajustarSaldoConAnticipoPrevio(Model modelo, Dinero anticipoPrevio) {
		modelo.addAttribute("anticipoPrevio", anticipoPrevio);
		Dinero total = (Dinero) modelo.getAttribute("total");
		Object aplicadoObj = modelo.getAttribute("pagoMontoCentavos");
		long nuevo = aplicadoObj instanceof Number numero ? numero.longValue() : 0;
		long saldo = total == null ? 0
				: Math.max(0, total.centavos() - anticipoPrevio.centavos() - nuevo);
		modelo.addAttribute("saldoVista", new Dinero(saldo));
	}

	private Usuario actor(Authentication autenticacion) {
		return usuarios.porUsername(autenticacion.getName())
			.orElseThrow(() -> new IllegalStateException(
					"La sesión no corresponde a un usuario de la base."));
	}

}
