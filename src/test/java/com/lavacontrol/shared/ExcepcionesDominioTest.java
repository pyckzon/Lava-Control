package com.lavacontrol.shared;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ExcepcionesDominioTest {

	@Test
	void reglaNegocioException_conservaMensajeYCausa() {
		Exception causa = new Exception("detalle");

		ReglaNegocioException ex = new ReglaNegocioException("no cumple la regla", causa);

		assertThat(ex).isInstanceOf(RuntimeException.class);
		assertThat(ex).hasMessage("no cumple la regla");
		assertThat(ex).hasCause(causa);
	}

	@Test
	void noEncontradoException_conservaMensajeYCausa() {
		Exception causa = new Exception("detalle");

		NoEncontradoException ex = new NoEncontradoException("cliente inexistente", causa);

		assertThat(ex).isInstanceOf(RuntimeException.class);
		assertThat(ex).hasMessage("cliente inexistente");
		assertThat(ex).hasCause(causa);
	}

	@Test
	void conflictoException_conservaMensajeYCausa() {
		Exception causa = new Exception("detalle");

		ConflictoException ex = new ConflictoException("usuario ya existente", causa);

		assertThat(ex).isInstanceOf(RuntimeException.class);
		assertThat(ex).hasMessage("usuario ya existente");
		assertThat(ex).hasCause(causa);
	}

	@Test
	void accesoDenegadoException_conservaMensajeYCausa() {
		Exception causa = new Exception("detalle");

		AccesoDenegadoException ex = new AccesoDenegadoException("rol no autorizado", causa);

		assertThat(ex).isInstanceOf(RuntimeException.class);
		assertThat(ex).hasMessage("rol no autorizado");
		assertThat(ex).hasCause(causa);
	}

	@Test
	void excepciones_admitenSoloMensaje() {
		assertThat(new ReglaNegocioException("mensaje")).hasMessage("mensaje");
		assertThat(new NoEncontradoException("mensaje")).hasMessage("mensaje");
		assertThat(new ConflictoException("mensaje")).hasMessage("mensaje");
		assertThat(new AccesoDenegadoException("mensaje")).hasMessage("mensaje");
	}

}
