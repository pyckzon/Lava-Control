package com.lavacontrol.shared;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Publica el {@link Reloj} de la aplicación. Es un bean único y explícito
 * para que toda la lógica de negocio (auditoría, folios, marcas de
 * actualización) lea la hora desde el mismo punto, y para que las pruebas
 * puedan sustituirlo por un reloj congelado sin tocar el código.
 */
@Configuration
public class RelojConfig {

	/** Reloj del sistema en UTC; las pruebas lo reemplazan por uno fijo. */
	@Bean
	Reloj reloj() {
		return new RelojSistema();
	}

}
