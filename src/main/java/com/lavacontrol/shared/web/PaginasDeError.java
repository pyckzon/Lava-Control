package com.lavacontrol.shared.web;

import org.springframework.boot.web.error.ErrorPage;
import org.springframework.boot.web.error.ErrorPageRegistrar;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;

/**
 * Páginas de error del navegador (ADR-059): el contenedor redirige403,404,
 *500 y las excepciones no capturadas a {@code /error/amigable}, que pinta la
 * vista {@code error} en español llano. Sin esto, un error de navegador
 * terminaba en el JSON de {@code /error} de Boot (con {@code status}999 cuando
 * el dispatch venía sin atributo de estado).
 *
 * <p>Los endpoints de {@code /actuator} quedan intactos: si el origen es de
 * actuator, el controlador los reenvía a {@code /error} y conservan su
 * respuesta JSON.</p>
 */
@Configuration
public class PaginasDeError {

	/** Registro de páginas de error de Boot (se aplica al arrancar). */
	@Bean
	ErrorPageRegistrar registroDePaginasDeError() {
		return registro -> {
			registro.addErrorPages(new ErrorPage(HttpStatus.NOT_FOUND, "/error/amigable"));
			registro.addErrorPages(new ErrorPage(HttpStatus.FORBIDDEN, "/error/amigable"));
			registro.addErrorPages(new ErrorPage(HttpStatus.INTERNAL_SERVER_ERROR,
					"/error/amigable"));
			registro.addErrorPages(new ErrorPage(Exception.class, "/error/amigable"));
		};
	}

}
