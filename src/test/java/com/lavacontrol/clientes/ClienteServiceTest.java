package com.lavacontrol.clientes;

import com.lavacontrol.audit.AuditoriaRepositoryFalso;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.RelojSistema;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reglas de clientes con dobles sin base (ADR-047, spec §5.5): operador y
 * administrador capturan, Soporte no; búsqueda sin acentos ni mayúsculas;
 * teléfono duplicado con confirmación explícita; baja lógica solo del
 * administrador y auditoría con antes y después.
 */
class ClienteServiceTest {

	private static final Instant AHORA = Instant.parse("2026-12-10T10:00:00Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private ClienteRepositoryFalso repositorio;
	private AuditoriaRepositoryFalso auditoria;
	private ClienteService servicio;

	@BeforeEach
	void preparar() {
		repositorio = new ClienteRepositoryFalso();
		auditoria = new AuditoriaRepositoryFalso();
		servicio = new ClienteService(repositorio,
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))),
				new RelojSistema(Clock.fixed(AHORA, ZONA)));
	}

	// ------------------------------------------------------------- búsqueda

	@Test
	void buscarSinConsultaDevuelveLosActivosYConConsultaFiltra() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);
		repositorio.sembrar(2, "Pedro Ruiz", "5559876543", true);
		repositorio.sembrar(3, "Cliente Inactivo", "5550000000", false);

		assertThat(servicio.buscar(null)).extracting(Cliente::nombre)
			.containsExactly("María Fernández", "Pedro Ruiz");
		assertThat(servicio.buscar("  ")).hasSize(2);
		assertThat(servicio.buscar("maria")).extracting(Cliente::nombre)
			.containsExactly("María Fernández");
		assertThat(servicio.buscar("987")).extracting(Cliente::nombre)
			.containsExactly("Pedro Ruiz");
	}

	@Test
	void coincidenciasPorTelefonoIgnoraLaFormaDeEscribirlo() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		assertThat(servicio.coincidencias("(555) 123-4567")).hasSize(1);
		assertThat(servicio.coincidencias("")).isEmpty();
		assertThat(servicio.coincidencias(null)).isEmpty();
	}

	@Test
	void buscarConComodinesDeLikeNoDevuelveClientes() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		// Un `%` o `_` tecleado en el mostrador es texto literal, no comodín
		// (ADR-048): no debe devolver el listado arbitrariamente.
		assertThat(servicio.buscar("%")).isEmpty();
		assertThat(servicio.buscar("_")).isEmpty();
		assertThat(servicio.buscar("%%")).isEmpty();
		assertThat(servicio.buscar("%maria%")).isEmpty();
		assertThat(servicio.buscar("maria")).extracting(Cliente::nombre)
			.containsExactly("María Fernández");
	}

	@Test
	void porIdInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.porId(99)).isInstanceOf(NoEncontradoException.class);
	}

	// ---------------------------------------------------------------- alta

	@Test
	void crearGuardaElClienteNormalizadoYAuditaElAlta() {
		long id = servicio.crear("  María   Fernández ", "5551234567", " Calle 1 #2 ",
				" Tocar timbre ", false, administrador());

		Cliente creado = repositorio.porId(id).orElseThrow();
		assertThat(creado.nombre()).isEqualTo("María   Fernández");
		assertThat(creado.nombreNormalizado()).isEqualTo("maria fernandez");
		assertThat(creado.telefono()).isEqualTo("5551234567");
		assertThat(creado.telefonoNormalizado()).isEqualTo("5551234567");
		assertThat(creado.direccion()).isEqualTo("Calle 1 #2");
		assertThat(creado.notas()).isEqualTo("Tocar timbre");
		assertThat(creado.activo()).isTrue();

		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.entidad()).isEqualTo("CLIENTE");
			assertThat(evento.entidadId()).isEqualTo(String.valueOf(id));
			assertThat(evento.accion()).isEqualTo("CLIENTE_CREADO");
			assertThat(evento.actorId()).isEqualTo(7L);
			assertThat(evento.antes()).isNull();
			assertThat(evento.despues()).contains("\"nombre\":\"María   Fernández\"");
		});
	}

	@Test
	void operadorTambienPuedeCrearClientes() {
		long id = servicio.crear("Pedro Ruiz", "5559876543", "", "", false, operador());

		assertThat(repositorio.porId(id)).isPresent();
	}

	@Test
	void crearConTelefonoDuplicadoSinConfirmarAvisaYNoEscribe() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		assertThatThrownBy(() -> servicio.crear("Otra Persona", "5551234567", "", "", false,
				operador()))
			.isInstanceOf(TelefonoDuplicadoException.class)
			.satisfies(e -> assertThat(((TelefonoDuplicadoException) e).coincidencias())
				.extracting(Cliente::nombre).containsExactly("María Fernández"));

		assertThat(repositorio.insertados()).isZero();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void crearConTelefonoDuplicadoConfirmadoSiEscribePorqueUnaCasaComparteNumero() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		long id = servicio.crear("José Fernández", "5551234567", "", "", true, operador());

		assertThat(repositorio.porId(id)).isPresent();
		assertThat(repositorio.insercionesPorTelefono("5551234567")).isEqualTo(2);
	}

	@Test
	void soporteNoPuedeCrearClientes() {
		assertThatThrownBy(() -> servicio.crear("Alguien", "5551234567", "", "", false,
				soporte())).isInstanceOf(AccessDeniedException.class);

		assertThat(repositorio.insertados()).isZero();
	}

	@Test
	void crearConDatosInvalidosNoEscribe() {
		assertThatThrownBy(() -> servicio.crear("", "5551234567", "", "", false, operador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("nombre"));

		assertThat(repositorio.insertados()).isZero();
	}

	// ------------------------------------- teléfono y campos opcionales (ADR-058)

	@Test
	void crearSinTelefonoNiDireccionSeGuardaVacio() {
		// Solo el nombre es obligatorio: sin teléfono no hay duplicado que
		// consultar y la dirección vacía se guarda vacía.
		long id = servicio.crear("Sin Contacto", "", "", "", false, operador());

		Cliente creado = repositorio.porId(id).orElseThrow();
		assertThat(creado.nombre()).isEqualTo("Sin Contacto");
		assertThat(creado.telefono()).isEmpty();
		assertThat(creado.telefonoNormalizado()).isEmpty();
		assertThat(creado.direccion()).isEmpty();
		assertThat(auditoria.todasPorOrdenDeId()).singleElement()
			.satisfies(evento -> assertThat(evento.accion()).isEqualTo("CLIENTE_CREADO"));
	}

	@Test
	void crearConTelefonoInvalidoSeRechazaSinPersistir() {
		// ADR-058:9 o11 dígitos y cualquier letra, espacio, guion o
		// paréntesis se rechazan; no se escribe nada, ni el nombre.
		String motivo = "Escriba un teléfono de 10 dígitos, sin espacios ni símbolos.";
		for (String invalido : List.of("123456789", "12345678901", "555123456X",
				"555 1234567", "555-123-4567", "(555)1234567")) {
			assertThatThrownBy(() -> servicio.crear("Cliente Mal Telefonado", invalido,
					"", "", false, operador()))
				.isInstanceOf(ValidacionException.class)
				.satisfies(e -> assertThat(((ValidacionException) e).errores())
					.containsEntry("telefono", motivo));
		}

		assertThat(repositorio.insertados()).isZero();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void editarAVacioBorraElTelefonoSinConsultarDuplicados() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);
		repositorio.sembrar(2, "Pedro Ruiz", "5559876543", true);

		// Vaciar el teléfono no es duplicado de nadie: se borra y se audita.
		servicio.editar(1, "María Fernández", "", "Calle Nueva #1", "", false, operador());

		Cliente editado = repositorio.porId(1).orElseThrow();
		assertThat(editado.telefono()).isEmpty();
		assertThat(editado.telefonoNormalizado()).isEmpty();
		assertThat(editado.direccion()).isEqualTo("Calle Nueva #1");
		assertThat(auditoria.todasPorOrdenDeId()).singleElement()
			.satisfies(evento -> assertThat(evento.accion()).isEqualTo("CLIENTE_EDITADO"));
	}

	// -------------------------------------------------------------- editar

	@Test
	void editarCambiaLosDatosYAuditaElAntesYElDespues() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		servicio.editar(1, "María F. López", "5557654321", "Calle 9 #9", "Nueva nota",
				false, operador());

		Cliente editado = repositorio.porId(1).orElseThrow();
		assertThat(editado.nombreNormalizado()).isEqualTo("maria f. lopez");
		assertThat(editado.telefonoNormalizado()).isEqualTo("5557654321");

		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("CLIENTE_EDITADO");
			assertThat(evento.antes()).contains("\"telefono\":\"5551234567\"");
			assertThat(evento.despues()).contains("\"telefono\":\"5557654321\"");
		});
	}

	@Test
	void editarConDatosInvalidosNoEscribeNiAudita() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		assertThatThrownBy(() -> servicio.editar(1, "María", "123", "", "", false, operador()))
			.isInstanceOf(ValidacionException.class);

		assertThat(repositorio.porId(1).orElseThrow().telefono()).isEqualTo("5551234567");
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void editarUnClienteInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.editar(99, "María", "5551234567", "", "",
				false, operador())).isInstanceOf(NoEncontradoException.class);
	}

	@Test
	void editarHaciaElTelefonoDeOtroClienteAvisaSinConfirmarYNoEscribe() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);
		repositorio.sembrar(2, "Pedro Ruiz", "5559876543", true);

		assertThatThrownBy(() -> servicio.editar(1, "María Fernández", "5559876543", "", "",
				false, operador()))
			.isInstanceOf(TelefonoDuplicadoException.class)
			.satisfies(e -> assertThat(((TelefonoDuplicadoException) e).coincidencias())
				.extracting(Cliente::id).containsExactly(2L));

		assertThat(repositorio.porId(1).orElseThrow().telefonoNormalizado())
			.isEqualTo("5551234567");
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void editarHaciaUnTelefonoDuplicadoConfirmadoSiActualiza() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);
		repositorio.sembrar(2, "Pedro Ruiz", "5559876543", true);

		servicio.editar(1, "María Fernández", "5559876543", "", "", true, operador());

		assertThat(repositorio.porId(1).orElseThrow().telefonoNormalizado())
			.isEqualTo("5559876543");
	}

	@Test
	void editarHaciaUnTelefonoLibreNoLanzaAunqueNoSeConfirme() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		servicio.editar(1, "María Fernández", "5550000000", "", "", false, operador());

		assertThat(repositorio.porId(1).orElseThrow().telefonoNormalizado())
			.isEqualTo("5550000000");
	}

	@Test
	void editarManteniendoElMismoTelefonoNoConsultaDuplicados() {
		// Dos clientes comparten el número: si se consultara, el propio id
		// quedaría excluido y este cambio no debería avisar igualmente.
		repositorio.sembrar(1, "María Fernández", "5551234567", true);
		repositorio.sembrar(2, "Pedro Ruiz", "5551234567", true);

		servicio.editar(1, "María F. López", "5551234567", "", "", false, operador());

		Cliente editado = repositorio.porId(1).orElseThrow();
		assertThat(editado.nombreNormalizado()).isEqualTo("maria f. lopez");
		assertThat(editado.telefonoNormalizado()).isEqualTo("5551234567");
	}

	@Test
	void soporteNoPuedeEditarClientes() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		assertThatThrownBy(() -> servicio.editar(1, "María", "5557654321", "", "", false,
				soporte())).isInstanceOf(AccessDeniedException.class);

		assertThat(repositorio.porId(1).orElseThrow().telefono()).isEqualTo("5551234567");
	}

	// ---------------------------------------------------------- desactivar

	@Test
	void soloElAdministradorPuedeDesactivarYQuedaAuditado() {
		repositorio.sembrar(1, "María Fernández", "5551234567", true);

		assertThatThrownBy(() -> servicio.desactivar(1, operador()))
			.isInstanceOf(AccessDeniedException.class);
		assertThat(repositorio.porId(1).orElseThrow().activo()).isTrue();

		servicio.desactivar(1, administrador());

		assertThat(repositorio.porId(1).orElseThrow().activo()).isFalse();
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("CLIENTE_DESACTIVADO");
			assertThat(evento.despues()).contains("\"activo\":false");
		});
	}

	@Test
	void desactivarUnClienteYaInactivoNoDuplicaEventos() {
		repositorio.sembrar(1, "María Fernández", "5551234567", false);

		servicio.desactivar(1, administrador());

		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	// ----------------------------------------------------------- validación

	@Test
	void validarNombreEnSuLimiteDeOchentaEsValidoYElOchentaYUnoNo() {
		assertThat(servicio.validar("n".repeat(80), "5551234567", "", "")).isEmpty();
		assertThat(servicio.validar("n".repeat(81), "5551234567", "", ""))
			.containsKey("nombre");
	}

	@Test
	void validarTelefonoOVacioEsValidoYElFormatoIncorrectoSeRechaza() {
		// ADR-058: opcional; si viene, exactamente10 dígitos.
		assertThat(servicio.validar("María", "", "", "")).isEmpty();
		assertThat(servicio.validar("María", null, "", "")).isEmpty();
		assertThat(servicio.validar("María", "5551234567", "", "")).isEmpty();

		// El motivo es único, va junto al campo y no se corrige en silencio.
		String motivo = "Escriba un teléfono de 10 dígitos, sin espacios ni símbolos.";
		assertThat(servicio.validar("María", "123456789", "", ""))
			.containsEntry("telefono", motivo);
		assertThat(servicio.validar("María", "12345678901", "", ""))
			.containsEntry("telefono", motivo);
		assertThat(servicio.validar("María", "555123456X", "", ""))
			.containsEntry("telefono", motivo);
		assertThat(servicio.validar("María", "555 1234567", "", ""))
			.containsEntry("telefono", motivo);
		assertThat(servicio.validar("María", "555-123-4567", "", ""))
			.containsEntry("telefono", motivo);
		assertThat(servicio.validar("María", "(555)1234567", "", ""))
			.containsEntry("telefono", motivo);
		assertThat(servicio.validar("María", "5551234567 ", "", ""))
			.containsEntry("telefono", motivo);
	}

	@Test
	void validarDireccionYNotasEnSusLimites() {
		assertThat(servicio.validar("María", "5551234567", "d".repeat(120), "n".repeat(300)))
			.isEmpty();
		assertThat(servicio.validar("María", "5551234567", "d".repeat(121), ""))
			.containsKey("direccion");
		assertThat(servicio.validar("María", "5551234567", "", "n".repeat(301)))
			.containsKey("notas");
	}

	@Test
	void validarCamposObligatoriosNulos() {
		Map<String, String> errores = servicio.validar(null, null, null, null);

		// Solo el nombre es obligatorio: teléfono y dirección son opcionales
		// (ADR-058), así que un teléfono nulo no es un error.
		assertThat(errores).containsOnlyKeys("nombre");
		assertThat(errores.get("nombre")).isEqualTo("Este campo es obligatorio.");
	}

	// ---------------------------------------------------------- normalizar

	@Test
	void normalizarNombreQuitaAcentosMayusculasYEspaciosDeMas() {
		assertThat(ClienteService.normalizarNombre("  María   Fernández ")).isEqualTo(
				"maria fernandez");
		assertThat(ClienteService.normalizarNombre("NIÑO")).isEqualTo("nino");
		assertThat(ClienteService.normalizarNombre(null)).isEmpty();
	}

	@Test
	void soloDigitosQuitaTodoLoQueNoSeaNumero() {
		assertThat(ClienteService.soloDigitos("+52 (55) 0102-0301")).isEqualTo("525501020301");
		assertThat(ClienteService.soloDigitos(null)).isEmpty();
	}

	// ---------------------------------------------------------------- apoyo

	private static Usuario administrador() {
		return usuario(Rol.ADMINISTRADOR);
	}

	private static Usuario operador() {
		return usuario(Rol.OPERADOR);
	}

	private static Usuario soporte() {
		return usuario(Rol.SOPORTE);
	}

	private static Usuario usuario(Rol rol) {
		return new Usuario(7, "persona", "hash", "Persona", rol, true, AHORA, AHORA);
	}

}
