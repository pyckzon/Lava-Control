package com.lavacontrol.shared.web;

import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ReglaNegocioException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.ModelAndView;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mapeo HTTP de las excepciones de dominio (spec §12 y §16.3): 403 para el
 * rol no autorizado y 422 para una regla de negocio. El 403 solo se llega a
 * invocar desde el servicio porque el filtro de seguridad corta antes las
 * rutas de órdenes; por eso se prueba el traductor directamente.
 */
class ErroresWebTest {

	@Test
	void accesoDenegadoResponde403() {
		ModelAndView vista = new ErroresWeb()
			.accesoDenegado(new AccesoDenegadoException("Solo el administrador puede cancelar."));

		assertThat(vista.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(vista.getViewName()).isEqualTo("error");
		assertThat(vista.getModel().get("mensaje"))
			.isEqualTo("Solo el administrador puede cancelar.");
	}

	@Test
	void reglaDeNegocioResponde422() {
		ModelAndView vista = new ErroresWeb()
			.reglaDeNegocio(new ReglaNegocioException("La cancelación requiere un motivo."));

		assertThat(vista.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
		assertThat(vista.getViewName()).isEqualTo("error");
		assertThat(vista.getModel().get("mensaje"))
			.isEqualTo("La cancelación requiere un motivo.");
	}

}
