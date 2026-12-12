package com.lavacontrol.shared.web;

import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Deja {@link Formato} disponible en todas las plantillas como
 * {@code ${formato.pesos(...)}} y {@code ${formato.kilogramos(...)}}, sin que
 * cada controlador tenga que agregarlo al modelo.
 */
@ControllerAdvice
public class FormatoGlobal {

	private static final Formato FORMATO = new Formato();

	@ModelAttribute
	public void agregarFormato(Model modelo) {
		modelo.addAttribute("formato", FORMATO);
	}

}
