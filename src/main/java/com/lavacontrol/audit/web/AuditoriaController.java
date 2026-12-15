package com.lavacontrol.audit.web;

import com.lavacontrol.audit.AuditoriaFila;
import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.shared.LavaBusinessProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.OptionalLong;

/**
 * Pantalla de auditoría (spec §13 y §14): búsqueda paginada con filtros por
 * entidad, acción, actor y fecha, más la verificación de la cadena de hash.
 */
@Controller
@RequestMapping("/auditoria")
public class AuditoriaController {

	private static final int TAMANO_PAGINA = 25;

	private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ISO_LOCAL_DATE;

	private final AuditoriaService servicio;
	private final AuditoriaRepository repositorio;
	private final LavaBusinessProperties negocio;

	public AuditoriaController(AuditoriaService servicio, AuditoriaRepository repositorio,
			LavaBusinessProperties negocio) {
		this.servicio = servicio;
		this.repositorio = repositorio;
		this.negocio = negocio;
	}

	@GetMapping
	public String lista(
			@RequestParam(defaultValue = "") String entidad,
			@RequestParam(defaultValue = "") String accion,
			@RequestParam(defaultValue = "") String actor,
			@RequestParam(defaultValue = "") String desde,
			@RequestParam(defaultValue = "") String hasta,
			@RequestParam(defaultValue = "1") int pagina,
			Model modelo) {
		agregarListado(modelo, entidad, accion, actor, desde, hasta, pagina);
		return "auditoria";
	}

	@PostMapping("/verificar")
	public String verificar(
			@RequestParam(defaultValue = "") String entidad,
			@RequestParam(defaultValue = "") String accion,
			@RequestParam(defaultValue = "") String actor,
			@RequestParam(defaultValue = "") String desde,
			@RequestParam(defaultValue = "") String hasta,
			@RequestParam(defaultValue = "1") int pagina,
			Model modelo) {
		OptionalLong roto = servicio.verificarCadena();
		modelo.addAttribute("verificado", true);
		modelo.addAttribute("cadenaIntegra", roto.isEmpty());
		modelo.addAttribute("idRoto", roto.isPresent() ? roto.getAsLong() : null);
		modelo.addAttribute("totalVerificados", repositorio.contar(null, null, null, null, null));
		agregarListado(modelo, entidad, accion, actor, desde, hasta, pagina);
		return "auditoria";
	}

	private void agregarListado(Model modelo, String entidadTexto, String accionTexto,
			String actorTexto, String desdeTexto, String hastaTexto, int pagina) {
		String entidad = vacioANulo(entidadTexto);
		String accion = vacioANulo(accionTexto);
		String actor = vacioANulo(actorTexto);
		RangoFechas rango = rango(desdeTexto, hastaTexto);

		int paginaReal = Math.max(1, pagina);
		long total = repositorio.contar(entidad, accion, actor, rango.desde, rango.hasta);
		int offset = (paginaReal - 1) * TAMANO_PAGINA;
		// La pantalla muestra etiquetas en lenguaje llano (Fase 1.1): los
		// códigos crudos de la base («USUARIO», «ORDEN_CREADA») no se ven.
		List<FilaVista> eventos = repositorio.buscar(entidad, accion, actor,
				rango.desde, rango.hasta, TAMANO_PAGINA, offset).stream()
			.map(fila -> new FilaVista(fila,
					etiquetaEntidad(fila.evento().entidad()),
					etiquetaAccion(fila.evento().accion())))
			.toList();

		modelo.addAttribute("eventos", eventos);
		modelo.addAttribute("total", total);
		modelo.addAttribute("pagina", paginaReal);
		modelo.addAttribute("totalPaginas", Math.max(1, (total + TAMANO_PAGINA - 1) / TAMANO_PAGINA));
		modelo.addAttribute("entidad", entidadTexto);
		modelo.addAttribute("accion", accionTexto);
		modelo.addAttribute("actor", actorTexto);
		modelo.addAttribute("desde", desdeTexto);
		modelo.addAttribute("hasta", hastaTexto);
		modelo.addAttribute("fechaInvalida", rango.invalida);
	}

	private static String vacioANulo(String texto) {
		return texto == null || texto.isBlank() ? null : texto.trim();
	}

	private RangoFechas rango(String desdeTexto, String hastaTexto) {
		LocalDate desde = null;
		LocalDate hasta = null;
		boolean invalida = false;
		try {
			desde = parse(desdeTexto);
		}
		catch (DateTimeException e) {
			invalida = true;
		}
		try {
			hasta = parse(hastaTexto);
		}
		catch (DateTimeException e) {
			invalida = true;
		}
		ZoneId zona = negocio.zona();
		Instant desdeInstante = desde == null ? null : desde.atStartOfDay(zona).toInstant();
		// Límite superior inclusivo: todo el día `hasta` en la zona del negocio.
		Instant hastaInstante = (hasta == null) ? null
				: hasta.plusDays(1).atStartOfDay(zona).toInstant().minusMillis(1);
		return new RangoFechas(desdeInstante, hastaInstante, invalida);
	}

	private static LocalDate parse(String texto) {
		if (texto == null || texto.isBlank()) {
			return null;
		}
		return LocalDate.parse(texto.trim(), FORMATO_FECHA);
	}

	private record RangoFechas(Instant desde, Instant hasta, boolean invalida) {
	}

	/** Fila de la pantalla: evento, actor y etiquetas legibles (Fase 1.1). */
	record FilaVista(AuditoriaFila fila, String entidadEtiqueta, String accionEtiqueta) {
	}

	/** Etiqueta llana de la entidad; desconocida → se humaniza el código. */
	static String etiquetaEntidad(String entidad) {
		if (entidad == null || entidad.isBlank()) {
			return "—";
		}
		return switch (entidad.trim().toUpperCase(java.util.Locale.ROOT)) {
			case "USUARIO" -> "Usuario";
			case "CLIENTE" -> "Cliente";
			case "ORDEN" -> "Orden";
			case "SERVICIO" -> "Servicio";
			case "VARIANTE" -> "Precio";
			case "NEGOCIO" -> "Negocio";
			case "TICKET" -> "Ticket";
			default -> humanizar(entidad);
		};
	}

	/** Etiqueta llana de la acción; desconocida → se humaniza el código. */
	static String etiquetaAccion(String accion) {
		if (accion == null || accion.isBlank()) {
			return "—";
		}
		return switch (accion.trim().toUpperCase(java.util.Locale.ROOT)) {
			case "SETUP_ADMIN" -> "Se creó el primer administrador";
			case "USUARIO_CREADO" -> "Usuario creado";
			case "USUARIO_DESACTIVADO" -> "Usuario desactivado";
			case "USUARIO_ROL_CAMBIADO" -> "Rol del usuario cambiado";
			case "PASSWORD_RESET" -> "Contraseña restablecida";
			case "CLIENTE_CREADO" -> "Cliente creado";
			case "CLIENTE_EDITADO" -> "Cliente actualizado";
			case "CLIENTE_DESACTIVADO" -> "Cliente desactivado";
			case "ORDEN_CREADA" -> "Orden creada";
			case "ORDEN_EDITADA" -> "Orden actualizada";
			case "ORDEN_ESTADO" -> "Estado de la orden cambiado";
			case "COSTURA_AUTORIZADA" -> "Costura autorizada";
			case "COSTURA_RECHAZADA" -> "Costura rechazada";
			case "SERVICIO_CREADO" -> "Servicio creado";
			case "SERVICIO_EDITADO" -> "Servicio actualizado";
			case "SERVICIO_DESACTIVADO" -> "Servicio desactivado";
			case "SERVICIO_TRAMOS_ACTUALIZADOS" -> "Precios por cantidad actualizados";
			case "VARIANTE_CREADA" -> "Precio creado";
			case "VARIANTE_EDITADA" -> "Precio actualizado";
			case "PRECIO_CAMBIADO" -> "Precio actualizado";
			case "LOGIN_OK" -> "Inicio de sesión";
			case "LOGIN_FALLO" -> "Inicio de sesión fallido";
			case "LOGOUT" -> "Cierre de sesión";
			case "NEGOCIO_EDITADO" -> "Datos del negocio actualizados";
			case "TICKET_IMPRESO" -> "Ticket impreso";
			case "TICKET_REIMPRESO" -> "Ticket reimpreso";
			case "TICKET_FALLIDO" -> "Ticket fallido";
			default -> humanizar(accion);
		};
	}

	/**
	 * Código desconocido → texto llano: guiones bajos por espacios y solo la
	 * primera letra en mayúscula («ACCION_NUEVA» → «Accion nueva»), sin
	 * inventar una traducción que no existe.
	 */
	private static String humanizar(String codigo) {
		String limpio = codigo.trim().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
		return limpio.isEmpty() ? "—"
				: Character.toUpperCase(limpio.charAt(0)) + limpio.substring(1);
	}

}
