package com.lavacontrol.shared.web;

import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.ReglaNegocioException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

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

	/** Ruta inexistente (ADR-059):404 en español llano, sin JSON. */
	@ExceptionHandler(NoHandlerFoundException.class)
	public ModelAndView rutaInexistente(NoHandlerFoundException e) {
		return paginaNoEncontrada();
	}

	/** Recurso estático inexistente (ADR-059): mismo404 amigable. */
	@ExceptionHandler(NoResourceFoundException.class)
	public ModelAndView recursoInexistente(NoResourceFoundException e) {
		return paginaNoEncontrada();
	}

	private static ModelAndView paginaNoEncontrada() {
		return vista(HttpStatus.NOT_FOUND, "Página no encontrada",
				"La página que busca no existe o cambió de dirección.");
	}

	@ExceptionHandler(ConflictoException.class)
	public ModelAndView conflicto(ConflictoException e) {
		return vista(HttpStatus.CONFLICT, "Operación no disponible", e.getMessage());
	}

	/** El rol del actor no está autorizado (spec §12): HTTP 403. */
	@ExceptionHandler(AccesoDenegadoException.class)
	public ModelAndView accesoDenegado(AccesoDenegadoException e) {
		return vista(HttpStatus.FORBIDDEN, "Sin permiso", e.getMessage());
	}

	/** Una regla de negocio se incumple (spec §7 y §9): HTTP 422. */
	@ExceptionHandler(ReglaNegocioException.class)
	public ModelAndView reglaDeNegocio(ReglaNegocioException e) {
		return vista(HttpStatus.UNPROCESSABLE_ENTITY, "No se pudo completar", e.getMessage());
	}

	private static ModelAndView vista(HttpStatus estado, String titulo, String mensaje) {
		ModelAndView vista = new ModelAndView("error");
		vista.setStatus(estado);
		vista.addObject("titulo", titulo);
		vista.addObject("mensaje", mensaje);
		return vista;
	}

}
