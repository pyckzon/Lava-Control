package com.lavacontrol.negocio;

import com.lavacontrol.audit.AuditoriaRepositoryFalso;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
import com.lavacontrol.shared.LavaBusinessProperties;
import com.lavacontrol.shared.RelojSistema;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reglas de {@link NegocioService} con dobles sin base (ADR-045): valores por
 * defecto cuando no hay fila, recorte antes de guardar, validación por campo
 * en su caso normal, en su límite y en su caso inválido, y la auditoría
 * {@code NEGOCIO_EDITADO} con el antes y el después.
 */
class NegocioServiceTest {

	private static final Instant AHORA = Instant.parse("2026-12-08T10:15:30Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private static final String TELEFONO_7 = "1234567";
	/** 20 caracteres exactos: dígitos y espacios, el límite superior válido. */
	private static final String TELEFONO_20 = "1234567890 123456789";

	private NegocioRepositoryFalso repositorio;
	private AuditoriaRepositoryFalso auditoria;
	private NegocioService servicio;

	@BeforeEach
	void preparar() {
		repositorio = new NegocioRepositoryFalso();
		auditoria = new AuditoriaRepositoryFalso();
		servicio = new NegocioService(repositorio,
				new LavaBusinessProperties("America/Mexico_City", "Lava-Control", "", "", ""),
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))),
				new RelojSistema(Clock.fixed(AHORA, ZONA)));
	}

	// ------------------------------------------------------------- efectivo

	@Test
	void efectivoSinFilaDevuelveLosValoresPorDefectoNeutros() {
		DatosNegocio datos = servicio.efectivo();

		assertThat(datos.nombre()).isEqualTo("Lava-Control");
		assertThat(datos.direccion()).isEmpty();
		assertThat(datos.telefono()).isEmpty();
		assertThat(datos.lema()).isEmpty();
	}

	@Test
	void efectivoSinFilaNiNombreEnConfiguracionUsaElNombrePorDefecto() {
		NegocioService sinNombre = new NegocioService(repositorio,
				new LavaBusinessProperties("America/Mexico_City", "  ", null, null, null),
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))),
				new RelojSistema(Clock.fixed(AHORA, ZONA)));

		assertThat(sinNombre.efectivo().nombre()).isEqualTo("Lava-Control");
		assertThat(sinNombre.efectivo().lema()).isEmpty();
	}

	@Test
	void efectivoConFilaDevuelveLoCapturadoRecortado() {
		repositorio.guardar(new DatosNegocio("  Lava Limpia  ", " Calle 1 #2 ",
				" 555 010 2030 ", "  Tu ropa impecable "), AHORA);

		DatosNegocio datos = servicio.efectivo();

		assertThat(datos.nombre()).isEqualTo("Lava Limpia");
		assertThat(datos.direccion()).isEqualTo("Calle 1 #2");
		assertThat(datos.telefono()).isEqualTo("555 010 2030");
		assertThat(datos.lema()).isEqualTo("Tu ropa impecable");
	}

	// -------------------------------------------------------- guardarInicial

	@Test
	void guardarInicialGuardaLosDatosRecortadosSinAuditar() {
		DatosNegocio datos = new DatosNegocio("  Lava Limpia  ", "  Calle 1 #2  ",
				"  555 010 2030  ", "  Tu ropa impecable  ");

		servicio.guardarInicial(datos, 7L);

		assertThat(repositorio.actual()).contains(new DatosNegocio("Lava Limpia",
				"Calle 1 #2", "555 010 2030", "Tu ropa impecable"));
		assertThat(repositorio.vecesGuardado()).isOne();
		assertThat(repositorio.ultimaActualizacion()).contains(AHORA);
		// El setup queda auditado con SETUP_ADMIN; este alta no añade eventos.
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void guardarInicialAceptaElTelefonoEnSusLimitesDeSieteYVeinteCaracteres() {
		servicio.guardarInicial(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", TELEFONO_7, ""), 1L);
		servicio.guardarInicial(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", TELEFONO_20, ""), 1L);

		assertThat(repositorio.actual())
			.hasValueSatisfying(d -> assertThat(d.telefono()).isEqualTo(TELEFONO_20));
		assertThat(repositorio.vecesGuardado()).isEqualTo(2);
	}

	@Test
	void guardarInicialConTelefonoDeSeisCaracteresSeRechazaSinEscribir() {
		assertThatThrownBy(() -> servicio.guardarInicial(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", "123456", ""), 1L))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("telefono"));

		assertThat(repositorio.vecesGuardado()).isZero();
	}

	@Test
	void guardarInicialConNombreVacioSeRechazaSinEscribir() {
		assertThatThrownBy(() -> servicio.guardarInicial(
				new DatosNegocio("   ", "Calle 1 #2", TELEFONO_7, ""), 1L))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("nombreNegocio"));

		assertThat(repositorio.vecesGuardado()).isZero();
	}

	// ------------------------------------------------------------ actualizar

	@Test
	void actualizarCambiaLaFilaYAuditaElAntesYElDespues() {
		repositorio.guardar(new DatosNegocio("Lava Vieja", "Calle 1 #2", TELEFONO_7,
				"Viejo lema"), AHORA);

		servicio.actualizar(
				new DatosNegocio("Lava Nueva", "Calle 2 #3", "555 010 2030", "Lema nuevo"),
				7L);

		assertThat(repositorio.actual()).contains(new DatosNegocio("Lava Nueva",
				"Calle 2 #3", "555 010 2030", "Lema nuevo"));

		List<EventoAuditoria> eventos = auditoria.todasPorOrdenDeId();
		assertThat(eventos).singleElement().satisfies(evento -> {
			assertThat(evento.entidad()).isEqualTo("NEGOCIO");
			assertThat(evento.entidadId()).isEqualTo("1");
			assertThat(evento.accion()).isEqualTo("NEGOCIO_EDITADO");
			assertThat(evento.actorId()).isEqualTo(7L);
			assertThat(evento.antes())
				.isEqualTo("{\"direccion\":\"Calle 1 #2\",\"lema\":\"Viejo lema\","
						+ "\"nombre\":\"Lava Vieja\",\"telefono\":\"1234567\"}");
			assertThat(evento.despues())
				.isEqualTo("{\"direccion\":\"Calle 2 #3\",\"lema\":\"Lema nuevo\","
						+ "\"nombre\":\"Lava Nueva\",\"telefono\":\"555 010 2030\"}");
		});
	}

	@Test
	void actualizarSinFilaPreviaAuditaElAntesComoNulo() {
		servicio.actualizar(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", TELEFONO_7, ""), 1L);

		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.antes()).isNull();
			assertThat(evento.despues()).contains("\"nombre\":\"Lava Limpia\"");
		});
	}

	@Test
	void actualizarConDatosInvalidosNoEscribeNiAudita() {
		repositorio.guardar(
				new DatosNegocio("Lava Vieja", "Calle 1 #2", TELEFONO_7, ""), AHORA);

		assertThatThrownBy(() -> servicio.actualizar(
				new DatosNegocio("Lava Nueva", "Calle 1 #2", "12345", ""), 1L))
			.isInstanceOf(ValidacionException.class);

		assertThat(repositorio.actual())
			.hasValueSatisfying(d -> assertThat(d.nombre()).isEqualTo("Lava Vieja"));
		assertThat(repositorio.vecesGuardado()).isOne();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	// ------------------------------------------------------------- validar

	@Test
	void validarDatosCompletosNoProduceErrores() {
		Map<String, String> errores = servicio.validar(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", "555 010 2030", "Tu ropa impecable"));

		assertThat(errores).isEmpty();
	}

	@Test
	void validarDatosNulosProduceLosTresCamposObligatorios() {
		Map<String, String> errores = servicio.validar(null);

		assertThat(errores).containsOnlyKeys("nombreNegocio", "direccion", "telefono");
		assertThat(errores.values()).allSatisfy(m -> assertThat(m)
			.isEqualTo("Este campo es obligatorio."));
	}

	@Test
	void validarCamposVaciosProduceElErrorDeCadaCampo() {
		Map<String, String> errores = servicio.validar(
				new DatosNegocio("", "  ", "", null));

		assertThat(errores).containsOnlyKeys("nombreNegocio", "direccion", "telefono");
	}

	@Test
	void validarElNombreEnSuLimiteDeOchentaCaracteresEsValidoYElOchentaYUnoSeRechaza() {
		assertThat(servicio.validar(new DatosNegocio("n".repeat(80), "Calle 1 #2",
				TELEFONO_7, ""))).isEmpty();

		assertThat(servicio.validar(new DatosNegocio("n".repeat(81), "Calle 1 #2",
				TELEFONO_7, ""))).containsKey("nombreNegocio");
	}

	@Test
	void validarLaDireccionEnSuLimiteDeCientoVeinteCaracteresEsValidaYElCientoVeintiunoSeRechaza() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "d".repeat(120),
				TELEFONO_7, ""))).isEmpty();

		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "d".repeat(121),
				TELEFONO_7, ""))).containsKey("direccion");
	}

	@Test
	void validarElLemaEnSuLimiteDeCientoVeinteCaracteresEsValidoYElCientoVeintiunoSeRechaza() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_7, "l".repeat(120)))).isEmpty();

		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_7, "l".repeat(121)))).containsKey("lema");
	}

	@Test
	void validarElLemaVacioYNuloEsValido() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_7, ""))).isEmpty();
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_7, null))).isEmpty();
	}

	@Test
	void validarElTelefonoEnSusLimitesDeSieteYVeinteCaracteresEsValido() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_7, ""))).isEmpty();
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_20, ""))).isEmpty();
	}

	@Test
	void validarElTelefonoDeSeisYDeVeintiunCaracteresSeRechaza() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				"123456", ""))).containsKey("telefono");
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				TELEFONO_20 + "7", ""))).containsKey("telefono");
	}

	@Test
	void validarElTelefonoConLetrasOSignosNoHabitualesSeRechaza() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				"call-555", ""))).containsKey("telefono");
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				"555.010.2030", ""))).containsKey("telefono");
	}

	@Test
	void validarElTelefonoConSignosHabitualesEsValido() {
		assertThat(servicio.validar(new DatosNegocio("Lava Limpia", "Calle 1 #2",
				"+52 (55) 0102-030", ""))).isEmpty();
	}

}
