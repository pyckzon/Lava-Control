package com.lavacontrol.identity.web;

import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioService;
import com.lavacontrol.shared.LavaBusinessProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Panel del día (spec §14). Muestra la fecha de negocio y accesos rápidos;
 * los conteos de órdenes llegan con el módulo {@code order}, fuera de esta
 * entrega.
 *
 * <p>La identidad mostrada sale de {@link NegocioService#efectivo()}
 * (ADR-045); la zona horaria sigue en configuración porque no es un dato
 * capturado en el setup.</p>
 */
@Controller
public class PanelController {

	private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

	private final NegocioService negocio;
	private final LavaBusinessProperties configuracion;

	public PanelController(NegocioService negocio, LavaBusinessProperties configuracion) {
		this.negocio = negocio;
		this.configuracion = configuracion;
	}

	@GetMapping("/")
	public String panel(Model modelo) {
		DatosNegocio datos = negocio.efectivo();
		modelo.addAttribute("fecha", LocalDate.now(configuracion.zona()).format(FORMATO_FECHA));
		modelo.addAttribute("negocioActual", datos);
		return "panel";
	}

}
