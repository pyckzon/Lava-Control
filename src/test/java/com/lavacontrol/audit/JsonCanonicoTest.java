package com.lavacontrol.audit;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * JSON canónico (spec §13): claves ordenadas alfabéticamente de forma
 * recursiva y sin espacios, para que dos serializaciones del mismo dato
 * produzcan exactamente el mismo texto y la cadena de hash no dependa del
 * orden de inserción.
 */
class JsonCanonicoTest {

	@Test
	void clavesOrdenadasAlfabeticamenteSinEspacios() {
		assertThat(JsonCanonico.deMapa(Map.of("b", 1, "a", 2, "c", 3)))
			.isEqualTo("{\"a\":2,\"b\":1,\"c\":3}");
	}

	@Test
	void dosMapasConLasMismasClavesEnDistintoOrdenProducenElMismoTexto() {
		Map<String, Object> primero = new LinkedHashMap<>();
		primero.put("username", "duenio");
		primero.put("rol", "ADMINISTRADOR");
		primero.put("nombre", "Dueño");

		Map<String, Object> segundo = new LinkedHashMap<>();
		segundo.put("nombre", "Dueño");
		segundo.put("rol", "ADMINISTRADOR");
		segundo.put("username", "duenio");

		assertThat(JsonCanonico.deMapa(primero)).isEqualTo(JsonCanonico.deMapa(segundo));
	}

	@Test
	void clavesAnidadasTambienSeOrdenan() {
		Map<String, Object> anidado = new LinkedHashMap<>();
		anidado.put("z", Map.of("b", 1, "a", 2));
		anidado.put("a", 1);

		assertThat(JsonCanonico.deMapa(anidado)).isEqualTo("{\"a\":1,\"z\":{\"a\":2,\"b\":1}}");
	}

	@Test
	void arraysConservanSuOrdenPeroLosObjetosSeOrdenan() {
		assertThat(JsonCanonico.canonizar("[ { \"b\" : 1 , \"a\" : 2 } , 3 ]"))
			.isEqualTo("[{\"a\":2,\"b\":1},3]");
	}

	@Test
	void canonizarNormalizaUnJsonConEspacios() {
		assertThat(JsonCanonico.canonizar("{ \"b\" : 1 , \"a\" : 2 }"))
			.isEqualTo(JsonCanonico.deMapa(Map.of("a", 2, "b", 1)));
	}

	@Test
	void canonizarEsIdempotente() {
		String unaVez = JsonCanonico.deMapa(Map.of("username", "duenio", "rol", "ADMINISTRADOR"));

		assertThat(JsonCanonico.canonizar(unaVez)).isEqualTo(unaVez);
	}

	@Test
	void escalarSinObjetoSeConserva() {
		assertThat(JsonCanonico.canonizar("42")).isEqualTo("42");
	}

	@Test
	void jsonInvalidoSeRechaza() {
		assertThatThrownBy(() -> JsonCanonico.canonizar("{"))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void jsonVacioSeRechaza() {
		assertThatThrownBy(() -> JsonCanonico.canonizar(""))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void jsonNuloSeRechaza() {
		assertThatThrownBy(() -> JsonCanonico.canonizar(null))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void mapaNuloSeRechaza() {
		assertThatThrownBy(() -> JsonCanonico.deMapa(null))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void textoPlanoSeEscapaSinAfectarLaClave() {
		assertThat(JsonCanonico.deMapa(Map.of("a", "x|y")))
			.isEqualTo("{\"a\":\"x|y\"}");
	}

	@Test
	void listasDeValoresSeSerializanSinEspacios() {
		Map<String, Object> conLista = Map.of("items", List.of(1, 2, 3));

		assertThat(JsonCanonico.deMapa(conLista)).isEqualTo("{\"items\":[1,2,3]}");
	}

}
