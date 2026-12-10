package com.lavacontrol.audit;

import com.lavacontrol.shared.RelojSistema;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spec §13 y §16.1: cadena de hash válida, actor nulo firmado como cadena
 * vacía, detección de alteración y vectores SHA-256 conocidos.
 */
class AuditoriaServiceTest {

	private static final Instant AHORA = Instant.parse("2026-12-08T09:12:00Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private static final String SHA256_VACIO =
			"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
	private static final String SHA256_ABC =
			"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

	private AuditoriaRepositoryFalso repositorio;
	private AuditoriaService servicio;

	@BeforeEach
	void preparar() {
		repositorio = new AuditoriaRepositoryFalso();
		servicio = new AuditoriaService(repositorio, new RelojSistema(Clock.fixed(AHORA, ZONA)));
	}

	// ------------------------------------------------------- vectores SHA-256

	@Test
	void sha256DeCadenaVaciaCoincideConElVectorConocido() {
		assertThat(AuditoriaService.sha256Hexa("")).isEqualTo(SHA256_VACIO);
	}

	@Test
	void sha256DeAbcCoincideConElVectorConocido() {
		assertThat(AuditoriaService.sha256Hexa("abc")).isEqualTo(SHA256_ABC);
	}

	// -------------------------------------------------------------- payload

	@Test
	void payloadConActorNuloUsaCadenaVacia() {
		String payload = AuditoriaService.payload("USUARIO", "7", "LOGIN_FALLO", null,
				Instant.ofEpochMilli(1000L), null, null);

		assertThat(payload).isEqualTo("USUARIO|7|LOGIN_FALLO||1000|null|null");
	}

	@Test
	void payloadConActorUsaElIdComoTexto() {
		String payload = AuditoriaService.payload("USUARIO", "7", "LOGIN_OK", 7L,
				Instant.ofEpochMilli(1000L), null, "{\"rol\":\"ADMINISTRADOR\"}");

		assertThat(payload).isEqualTo(
				"USUARIO|7|LOGIN_OK|7|1000|null|{\"rol\":\"ADMINISTRADOR\"}");
	}

	// ------------------------------------------------------- cadena válida

	@Test
	void cadenaDeTresEventosSeVerificaSinRupturas() {
		servicio.registrar("USUARIO", "1", "SETUP_ADMIN", 1L, null, Map.of("username", "duenio"));
		servicio.registrar("USUARIO", "1", "LOGIN_OK", 1L, null,
				Map.of("username", "duenio", "rol", "ADMINISTRADOR"));
		servicio.registrar("USUARIO", "9", "LOGIN_FALLO", null, null,
				Map.of("username", "noexiste"));

		OptionalLong roto = servicio.verificarCadena();

		assertThat(roto).isEmpty();
		assertThat(repositorio.todosEnBase()).hasSize(3);
	}

	@Test
	void elPrimerEventoParteDeSesentaCeros() {
		EventoAuditoria primero = servicio.registrar("USUARIO", "1", "SETUP_ADMIN", 1L, null,
				Map.of("username", "duenio"));

		assertThat(primero.hashAnterior()).isEqualTo("0".repeat(64));
		assertThat(primero.hashActual())
			.isNotEqualTo(primero.hashAnterior())
			.hasSize(64);
	}

	@Test
	void elSegundoEventoEncadenaConElHashDelPrimero() {
		EventoAuditoria primero = servicio.registrar("USUARIO", "1", "SETUP_ADMIN", 1L, null,
				null);
		EventoAuditoria segundo = servicio.registrar("USUARIO", "1", "LOGIN_OK", 1L, null, null);

		assertThat(segundo.hashAnterior()).isEqualTo(primero.hashActual());
	}

	@Test
	void verificacionSobreCadenaVaciaEstaIntegra() {
		assertThat(servicio.verificarCadena()).isEmpty();
	}

	// ------------------------------------------------------ actor nulo

	@Test
	void eventoConActorNuloSeGuardaSinActor() {
		EventoAuditoria evento = servicio.registrar("USUARIO", "9", "LOGIN_FALLO", null, null,
				Map.of("username", "noexiste"));

		assertThat(evento.actorId()).isNull();
		assertThat(evento.entidadId()).isEqualTo("9");
		assertThat(evento.despues()).isEqualTo("{\"username\":\"noexiste\"}");
	}

	// ------------------------------------------------- detección de alteración

	@Test
	void alterarElContenidoDeUnEventoSeDetectaEnEseId() {
		servicio.registrar("USUARIO", "1", "SETUP_ADMIN", 1L, null, Map.of("username", "duenio"));
		EventoAuditoria segundo = servicio.registrar("USUARIO", "1", "LOGIN_OK", 1L, null,
				Map.of("username", "duenio", "rol", "ADMINISTRADOR"));
		servicio.registrar("USUARIO", "1", "LOGOUT", 1L, null, null);

		repositorio.alterar(segundo.id(), "{\"rol\":\"OPERADOR\",\"username\":\"duenio\"}");

		OptionalLong roto = servicio.verificarCadena();

		assertThat(roto).isPresent();
		assertThat(roto.getAsLong()).isEqualTo(segundo.id());
	}

	@Test
	void romperElHashAnteriorDeUnEventoSeDetectaEnEseId() {
		servicio.registrar("USUARIO", "1", "SETUP_ADMIN", 1L, null, null);
		EventoAuditoria segundo = servicio.registrar("USUARIO", "1", "LOGIN_OK", 1L, null, null);

		repositorio.romperHashAnterior(segundo.id(), "1".repeat(64));

		OptionalLong roto = servicio.verificarCadena();

		assertThat(roto).isPresent();
		assertThat(roto.getAsLong()).isEqualTo(segundo.id());
	}

	@Test
	void alterarElPrimerEventoSeDetectaEnElPrimerId() {
		EventoAuditoria primero = servicio.registrar("USUARIO", "1", "SETUP_ADMIN", 1L, null,
				Map.of("username", "duenio"));
		servicio.registrar("USUARIO", "1", "LOGIN_OK", 1L, null, null);

		repositorio.alterar(primero.id(), "{\"username\":\"otro\"}");

		OptionalLong roto = servicio.verificarCadena();

		assertThat(roto).isPresent();
		assertThat(roto.getAsLong()).isEqualTo(primero.id());
	}

}
