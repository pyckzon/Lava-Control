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
		List<AuditoriaFila> eventos = repositorio.buscar(entidad, accion, actor,
				rango.desde, rango.hasta, TAMANO_PAGINA, offset);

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

}
