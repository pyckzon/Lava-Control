package com.lavacontrol.shared.web;

import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.NoEncontradoException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

/**
 * Traduce las excepciones de dominio a respuestas HTTP con la vista
 * {@code error} (mensaje en español, sin detalles internos).
 */
@ControllerAdvice
public class ErroresWeb {

	@ExceptionHandler(NoEncontradoException.class)
	public ModelAndView noEncontrado(NoEncontradoException e) {
		return vista(HttpStatus.NOT_FOUND, "No encontrado", e.getMessage());
	}

	@ExceptionHandler(ConflictoException.class)
	public ModelAndView conflicto(ConflictoException e) {
		return vista(HttpStatus.CONFLICT, "Operación no disponible", e.getMessage());
	}

	private static ModelAndView vista(HttpStatus estado, String titulo, String mensaje) {
		ModelAndView vista = new ModelAndView("error");
		vista.setStatus(estado);
		vista.addObject("titulo", titulo);
		vista.addObject("mensaje", mensaje);
		return vista;
	}

}
