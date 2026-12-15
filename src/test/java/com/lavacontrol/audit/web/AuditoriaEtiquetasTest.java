package com.lavacontrol.audit.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Etiquetas llanas de la pantalla de auditoría (Fase 1.1): los códigos
 * crudos de la base no llegan a la pantalla; lo desconocido se humaniza
 * sin inventar traducción.
 */
class AuditoriaEtiquetasTest {

	@ParameterizedTest
	@CsvSource({
			"USUARIO,Usuario",
			"CLIENTE,Cliente",
			"ORDEN,Orden",
			"SERVICIO,Servicio",
			"VARIANTE,Precio",
			"NEGOCIO,Negocio",
			"TICKET,Ticket",
			"usuario,Usuario"
	})
	void lasEntidadesConocidasSeDicenEnLlano(String codigo, String esperado) {
		assertThat(AuditoriaController.etiquetaEntidad(codigo)).isEqualTo(esperado);
	}

	@ParameterizedTest
	@CsvSource({
			"USUARIO_CREADO,Usuario creado",
			"ORDEN_CREADA,Orden creada",
			"ORDEN_EDITADA,Orden actualizada",
			"ORDEN_ESTADO,Estado de la orden cambiado",
			"CLIENTE_CREADO,Cliente creado",
			"CLIENTE_EDITADO,Cliente actualizado",
			"CLIENTE_DESACTIVADO,Cliente desactivado",
			"USUARIO_DESACTIVADO,Usuario desactivado",
			"USUARIO_ROL_CAMBIADO,Rol del usuario cambiado",
			"SETUP_ADMIN,Se creó el primer administrador",
			"TICKET_IMPRESO,Ticket impreso",
			"TICKET_REIMPRESO,Ticket reimpreso",
			"TICKET_FALLIDO,Ticket fallido",
			"LOGIN_OK,Inicio de sesión",
			"LOGIN_FALLO,Inicio de sesión fallido",
			"LOGOUT,Cierre de sesión",
			"PASSWORD_RESET,Contraseña restablecida",
			"SERVICIO_CREADO,Servicio creado",
			"SERVICIO_EDITADO,Servicio actualizado",
			"SERVICIO_DESACTIVADO,Servicio desactivado",
			"SERVICIO_TRAMOS_ACTUALIZADOS,Precios por cantidad actualizados",
			"VARIANTE_CREADA,Precio creado",
			"VARIANTE_EDITADA,Precio actualizado",
			"PRECIO_CAMBIADO,Precio actualizado",
			"COSTURA_AUTORIZADA,Costura autorizada",
			"COSTURA_RECHAZADA,Costura rechazada",
			"NEGOCIO_EDITADO,Datos del negocio actualizados",
			"orden_creada,Orden creada"
	})
	void lasAccionesConocidasSeDicenEnLlano(String codigo, String esperado) {
		assertThat(AuditoriaController.etiquetaAccion(codigo)).isEqualTo(esperado);
	}

	@Test
	void unCodigoDesconocidoSeHumanizaSinGuionesBajos() {
		assertThat(AuditoriaController.etiquetaEntidad("ALMACEN")).isEqualTo("Almacen");
		assertThat(AuditoriaController.etiquetaAccion("FOO_BAR_BAZ")).isEqualTo("Foo bar baz");
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { "   " })
	void sinCodigoSeMuestraUnGuion(String codigo) {
		assertThat(AuditoriaController.etiquetaEntidad(codigo)).isEqualTo("—");
		assertThat(AuditoriaController.etiquetaAccion(codigo)).isEqualTo("—");
	}
}
