package com.lavacontrol.catalogo;

import com.lavacontrol.audit.AuditoriaRepositoryFalso;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.RelojSistema;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reglas del catálogo con dobles sin base (ADR-046, spec §5.4): alta con código
 * derivado, borrador sin precio, regla de venta, activación que falla con
 * motivo, baja lógica, comisiones y auditoría con antes y después. Cada regla
 * se prueba en su caso normal, en su límite y en su caso inválido.
 */
class CatalogoServiceTest {

	private static final Instant AHORA = Instant.parse("2026-12-10T09:00:00Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	private CatalogoRepositoryFalso repositorio;
	private AuditoriaRepositoryFalso auditoria;
	private CatalogoService servicio;

	@BeforeEach
	void preparar() {
		repositorio = new CatalogoRepositoryFalso();
		auditoria = new AuditoriaRepositoryFalso();
		servicio = new CatalogoService(repositorio,
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))));
	}

	// ------------------------------------------------------- regla de venta

	@Test
	void vendiblesExcluyeInactivosSinPrecioYVariantesApagadas() {
		repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 5000, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));
		repositorio.sembrar("BORRADOR", "Servicio sin precio", TipoCalculo.POR_PIEZA, true, 0, 0);
		repositorio.sembrar("APAGADO", "Servicio apagado", TipoCalculo.POR_KG, false, 0, 0,
				CatalogoRepositoryFalso.variante(2, 3, "Normal", 2000, true));
		repositorio.sembrar("SINPRECIO", "Variante en cero", TipoCalculo.POR_PIEZA, true, 0, 0,
				CatalogoRepositoryFalso.variante(3, 4, "Único", 0, true));
		repositorio.sembrar("VARIABLE", "Costura", TipoCalculo.PRECIO_VARIABLE, true, 0, 0);

		assertThat(servicio.vendibles()).extracting(Servicio::codigo)
			.containsExactly("LAVADO", "VARIABLE");
		assertThat(servicio.todos()).hasSize(5);
	}

	@Test
	void estadoDistingueActivoBorradorEInactivo() {
		Servicio borrador = repositorio.sembrar("B", "Borrador", TipoCalculo.POR_KG, true, 0, 0);
		Servicio inactivo = repositorio.sembrar("I", "Inactivo", TipoCalculo.POR_KG, false, 0, 0);
		Servicio activo = repositorio.sembrar("A", "Activo", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 3, "Normal", 2000, true));

		assertThat(borrador.estado()).isEqualTo("Borrador");
		assertThat(inactivo.estado()).isEqualTo("Inactivo");
		assertThat(activo.estado()).isEqualTo("Activo");
		assertThat(servicio.esVendible(activo)).isTrue();
		assertThat(servicio.esVendible(borrador)).isFalse();
	}

	@Test
	void esVendibleRechazaNull() {
		assertThatThrownBy(() -> servicio.esVendible(null))
			.isInstanceOf(NullPointerException.class);
	}

	/** El admin agrega un servicio de tintorería sin versión nueva (ADR-046). */
	@Test
	void unServicioPorPiezaSeAgregaYQuedaVendibleConSuVarianteUnica() {
		long id = servicio.crear(new AltaServicio("Traje de dos piezas", "POR_PIEZA", "0", "0",
				"Único", "18000", ""), administrador());

		Servicio creado = repositorio.porId(id).orElseThrow();

		assertThat(creado.codigo()).isEqualTo("TRAJE_DE_DOS_PIEZAS");
		assertThat(creado.requiereAutorizacion()).isFalse();
		assertThat(creado.estado()).isEqualTo("Activo");
		assertThat(creado.variantes()).singleElement().satisfies(v -> {
			assertThat(v.nombre()).isEqualTo("Único");
			assertThat(v.precioCentavos()).isEqualTo(18000);
		});
	}

	// ----------------------------------------------------------------- alta

	@Test
	void crearSinVarianteDejaUnBorradorQueNoSeVendePeroSiSeCompleta() {
		long id = servicio.crear(new AltaServicio("Tintorería", "POR_PIEZA", "0", "0",
				"", "", ""), administrador());

		Servicio creado = repositorio.porId(id).orElseThrow();
		assertThat(creado.activo()).isTrue();
		assertThat(creado.cobrable()).isFalse();
		assertThat(creado.vendible()).isFalse();
		assertThat(creado.estado()).isEqualTo("Borrador");

		servicio.agregarVariante(id, "Camisa", "5000", "", administrador());

		assertThat(repositorio.porId(id).orElseThrow().estado()).isEqualTo("Activo");
	}

	@Test
	void crearDerivaElCodigoYAgregaSufijoSiYaExiste() {
		servicio.crear(new AltaServicio("Lavado", "POR_KG", "5000", "0", "", "", ""),
				administrador());
		long segundo = servicio.crear(
				new AltaServicio("Lavado", "POR_KG", "5000", "0", "", "", ""), administrador());

		assertThat(repositorio.porId(segundo).orElseThrow().codigo()).isEqualTo("LAVADO_2");
	}

	@Test
	void crearUnTipoDePrecioVariableExigeAutorizacionYSinVariantesEsVendible() {
		Servicio creado = repositorio.porId(servicio.crear(
				new AltaServicio("Costura", "PRECIO_VARIABLE", "0", "0", "", "", ""),
				administrador())).orElseThrow();

		assertThat(creado.requiereAutorizacion()).isTrue();
		assertThat(creado.vendible()).isTrue();
	}

	@Test
	void crearAuditaElAltaYLaVarianteEnEseOrden() {
		long id = servicio.crear(new AltaServicio("Edredón grueso", "POR_TAMANO", "0", "0",
				"Matrimonial", "11000", "0"), administrador());

		List<EventoAuditoria> eventos = auditoria.todasPorOrdenDeId();
		assertThat(eventos).extracting(EventoAuditoria::accion)
			.containsExactly("SERVICIO_CREADO", "VARIANTE_CREADA");
		assertThat(eventos).allSatisfy(evento -> {
			assertThat(evento.actorId()).isEqualTo(7L);
			assertThat(evento.entidadId()).isNotBlank();
		});
		assertThat(eventos.get(0).entidadId()).isEqualTo(String.valueOf(id));
		assertThat(eventos.get(0).antes()).isNull();
		assertThat(eventos.get(0).despues()).contains("\"codigo\":\"EDREDON_GRUESO\"");
		assertThat(eventos.get(1).despues()).contains("\"precio_centavos\":11000");
	}

	@Test
	void crearConOperadorSeRechazaSinEscribir() {
		assertThatThrownBy(() -> servicio.crear(
				new AltaServicio("Lavado", "POR_KG", "5000", "0", "", "", ""), operador()))
			.isInstanceOf(AccessDeniedException.class);

		assertThat(repositorio.todos()).isEmpty();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void crearConDatosInvalidosNoEscribeNiAudita() {
		assertThatThrownBy(() -> servicio.crear(
				new AltaServicio("", "POR_KG", "5000", "0", "", "", ""), administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("nombre"));

		assertThat(repositorio.todos()).isEmpty();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	// ----------------------------------------------------------- validación

	@Test
	void validarAltaNulaProduceTodosLosObligatorios() {
		Map<String, String> errores = servicio.validar(null);

		assertThat(errores).containsOnlyKeys("nombre", "tipo", "minimoGramos",
				"minimoCentavos");
	}

	@Test
	void validarNombreEnSuLimiteDeSesentaEsValidoYElSesentaYUnoNo() {
		assertThat(servicio.validar(altaConNombre("n".repeat(60)))).isEmpty();
		assertThat(servicio.validar(altaConNombre("n".repeat(61)))).containsKey("nombre");
	}

	@Test
	void validarTipoVacioDesconocidoONoDisponibleSeRechaza() {
		assertThat(servicio.validar(altaConTipo(""))).containsKey("tipo");
		assertThat(servicio.validar(altaConTipo("NO_EXISTE"))).containsKey("tipo");
		assertThat(servicio.validar(altaConTipo("POR_ARTICULO")))
			.containsEntry("tipo", TipoCalculo.POR_ARTICULO.motivoNoDisponible());
		assertThat(servicio.validar(altaConTipo("DOMICILIO_KM")))
			.containsEntry("tipo", TipoCalculo.DOMICILIO_KM.motivoNoDisponible());
	}

	@Test
	void validarMinimosNegativosOVaciosSeRechazaYElCeroEsValido() {
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "-1", "0",
				"", "", ""))).containsKey("minimoGramos");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "abc", "0",
				"", "", ""))).containsEntry("minimoGramos", "Debe ser un número entero.");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "-5",
				"", "", ""))).containsKey("minimoCentavos");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "", "0",
				"", "", ""))).containsKey("minimoGramos");
	}

	@Test
	void validarVarianteExigeNombreYPrecioYControlaLaComision() {
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "0",
				"", "", "500"))).containsKey("varianteNombre");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "0",
				"Normal", "", ""))).containsKey("variantePrecio");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "0",
				"Normal", "-1", ""))).containsKey("variantePrecio");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "0",
				"Normal", "100001", ""))).containsEntry("variantePrecio",
				"El precio debe estar entre 0 y 100000 centavos.");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "0",
				"Normal", "100", "101"))).containsEntry("varianteComision",
				"La comisión no puede superar el precio.");
		assertThat(servicio.validar(new AltaServicio("Lavado", "POR_KG", "0", "0",
				"Normal", "100", "100"))).isEmpty();
	}

	// ------------------------------------------------------------- activar

	@Test
	void activarUnBorradorSinPrecioFallaConElMotivoYNoCambiaNada() {
		Servicio borrador = repositorio.sembrar("B", "Borrador", TipoCalculo.POR_KG, false, 0, 0);

		assertThatThrownBy(() -> servicio.activar(borrador.id(), administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("precio"));

		assertThat(repositorio.porId(borrador.id()).orElseThrow().activo()).isFalse();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void activarUnTipoNoImplementadoFallaConElMotivoDeTipo() {
		Servicio domicilio = repositorio.sembrar("DOMICILIO", "Domicilio",
				TipoCalculo.DOMICILIO_KM, false, 0, 3000,
				CatalogoRepositoryFalso.variante(1, 1, "Por km", 500, true));

		assertThatThrownBy(() -> servicio.activar(domicilio.id(), administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsEntry("tipo", TipoCalculo.DOMICILIO_KM.motivoNoDisponible()));
	}

	@Test
	void activarUnServicioInactivoConPrecioLoVuelveVendibleYLoAudita() {
		Servicio servicioInactivo = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG,
				false, 5000, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		servicio.activar(servicioInactivo.id(), administrador());

		assertThat(repositorio.porId(servicioInactivo.id()).orElseThrow().vendible()).isTrue();
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("SERVICIO_EDITADO");
			assertThat(evento.antes()).contains("\"activo\":false");
			assertThat(evento.despues()).contains("\"activo\":true");
		});
	}

	@Test
	void activarUnServicioYaVendibleNoDuplicaEventos() {
		Servicio activo = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		servicio.activar(activo.id(), administrador());

		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void activarUnServicioInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.activar(999, administrador()))
			.isInstanceOf(NoEncontradoException.class);
	}

	// ----------------------------------------------------------- desactivar

	@Test
	void desactivarEsBajaLogicaYAuditaElAntesYElDespues() {
		Servicio activo = repositorio.sembrar("TENIS", "Tenis", TipoCalculo.POR_PIEZA, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Único", 10000, true));

		servicio.desactivar(activo.id(), administrador());

		assertThat(repositorio.porId(activo.id()).orElseThrow().activo()).isFalse();
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("SERVICIO_DESACTIVADO");
			assertThat(evento.despues()).contains("\"activo\":false");
		});
	}

	@Test
	void desactivarUnServicioYaInactivoNoDuplicaEventos() {
		Servicio inactivo = repositorio.sembrar("VIEJO", "Viejo", TipoCalculo.POR_KG, false, 0, 0);

		servicio.desactivar(inactivo.id(), administrador());

		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void desactivarComoOperadorSeRechaza() {
		Servicio activo = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0);

		assertThatThrownBy(() -> servicio.desactivar(activo.id(), operador()))
			.isInstanceOf(AccessDeniedException.class);
	}

	// -------------------------------------------------------------- editar

	@Test
	void editarCambiaNombreYMinimosSinTocarCodigoNiTipo() {
		Servicio original = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true,
				5000, 0);

		servicio.editar(original.id(), "Lavado y planchado", "6000", "7500", administrador());

		Servicio editado = repositorio.porId(original.id()).orElseThrow();
		assertThat(editado.nombre()).isEqualTo("Lavado y planchado");
		assertThat(editado.codigo()).isEqualTo("LAVADO");
		assertThat(editado.tipo()).isEqualTo(TipoCalculo.POR_KG);
		assertThat(editado.minimoGramos()).isEqualTo(6000);
		assertThat(editado.minimoCentavos()).isEqualTo(7500);
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("SERVICIO_EDITADO");
			assertThat(evento.antes()).contains("\"nombre\":\"Lavado\"");
			assertThat(evento.despues()).contains("\"nombre\":\"Lavado y planchado\"");
		});
	}

	@Test
	void editarConNombreVacioOMinimoInvalidoNoEscribe() {
		Servicio original = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0);

		assertThatThrownBy(() -> servicio.editar(original.id(), "  ", "0", "0",
				administrador())).isInstanceOf(ValidacionException.class);
		assertThatThrownBy(() -> servicio.editar(original.id(), "Lavado", "-3", "0",
				administrador())).isInstanceOf(ValidacionException.class);

		assertThat(repositorio.porId(original.id()).orElseThrow().nombre()).isEqualTo("Lavado");
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void editarUnServicioInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.editar(999, "Lavado", "0", "0", administrador()))
			.isInstanceOf(NoEncontradoException.class);
	}

	// ----------------------------------------------------------- variantes

	@Test
	void agregarVarianteRepetidaEnElMismoServicioEsConflicto() {
		Servicio lavado = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		assertThatThrownBy(() -> servicio.agregarVariante(lavado.id(), "Normal", "2500", "",
				administrador())).isInstanceOf(ConflictoException.class);

		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void agregarVarianteAUnServicioInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.agregarVariante(999, "Normal", "2000", "",
				administrador())).isInstanceOf(NoEncontradoException.class);
	}

	@Test
	void editarVarianteConPrecioNuevoAuditaPrecioCambiado() {
		repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		servicio.editarVariante(1, "Normal", "2500", "", administrador());

		assertThat(repositorio.variantePorId(1).orElseThrow().precioCentavos()).isEqualTo(2500);
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("PRECIO_CAMBIADO");
			assertThat(evento.antes()).contains("\"precio_centavos\":2000");
			assertThat(evento.despues()).contains("\"precio_centavos\":2500");
		});
	}

	@Test
	void editarVarianteSinCambiarPrecioAuditaVarianteEditada() {
		repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		servicio.editarVariante(1, "Normal reforzado", "2000", "300", administrador());

		VarianteServicio editada = repositorio.variantePorId(1).orElseThrow();
		assertThat(editada.nombre()).isEqualTo("Normal reforzado");
		assertThat(editada.precioComisionCentavos()).isEqualTo(300L);
		assertThat(auditoria.todasPorOrdenDeId()).singleElement()
			.satisfies(evento -> assertThat(evento.accion()).isEqualTo("VARIANTE_EDITADA"));
	}

	@Test
	void editarVarianteInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.editarVariante(999, "Normal", "2000", "",
				administrador())).isInstanceOf(NoEncontradoException.class);
	}

	@Test
	void desactivarLaUltimaVarianteDejaElServicioSinVender() {
		Servicio lavado = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		servicio.desactivarVariante(1, administrador());

		assertThat(repositorio.porId(lavado.id()).orElseThrow().vendible()).isFalse();
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("VARIANTE_EDITADA");
			assertThat(evento.despues()).contains("\"activo\":false");
		});
	}

	@Test
	void activarUnaVarianteInactivaVuelveVendibleElServicio() {
		Servicio lavado = repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, false));

		servicio.activarVariante(1, administrador());

		assertThat(repositorio.porId(lavado.id()).orElseThrow().vendible()).isTrue();
	}

	@Test
	void activarUnaVarianteYaActivaNoDuplicaEventos() {
		repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, true));

		servicio.activarVariante(1, administrador());

		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void activarVarianteComoOperadorSeRechaza() {
		repositorio.sembrar("LAVADO", "Lavado", TipoCalculo.POR_KG, true, 0, 0,
				CatalogoRepositoryFalso.variante(1, 1, "Normal", 2000, false));

		assertThatThrownBy(() -> servicio.activarVariante(1, operador()))
			.isInstanceOf(AccessDeniedException.class);
	}

	// ------------------------------------------------------- código derivado

	@Test
	void derivarCodigoQuitaAcentosEspaciosYSignos() {
		assertThat(CatalogoService.derivarCodigo("Lavado Especial")).isEqualTo("LAVADO_ESPECIAL");
		assertThat(CatalogoService.derivarCodigo("Piñata  niños")).isEqualTo("PINATA_NINOS");
		assertThat(CatalogoService.derivarCodigo("  planchado--fino  ")).isEqualTo("PLANCHADO_FINO");
		assertThat(CatalogoService.derivarCodigo("   ")).isEqualTo("SERVICIO");
	}

	@Test
	void derivarCodigoRecortaACuarentaCaracteresSinDejarGuionBajoFinal() {
		String codigo = CatalogoService.derivarCodigo("a".repeat(39) + " b");

		assertThat(codigo).hasSize(39).doesNotEndWith("_");
		assertThat(CatalogoService.derivarCodigo("x".repeat(60))).hasSize(40);
	}

	// --------------------------------------------------- colisión de código

	@Test
	void unaColisionDeCodigoEntreLaComprobacionYElInsertoReintentaConSufijo() {
		CatalogoRepositoryFalso truco = new CatalogoRepositoryFalso() {
			private boolean primeraConsulta = true;
			private int inserciones;

			@Override
			public boolean existeCodigo(String codigo) {
				if (primeraConsulta) {
					// La comprobación ve el código libre, pero otra sesión lo
					// toma antes del inserto.
					primeraConsulta = false;
					return false;
				}
				return super.existeCodigo(codigo);
			}

			@Override
			public long insertarServicio(String codigo, String nombre, TipoCalculo tipo,
					long minimoGramos, long minimoCentavos, boolean requiereAutorizacion,
					boolean activo, int orden) {
				if (inserciones++ == 0) {
					throw new DuplicateKeyException("código ya tomado: " + codigo);
				}
				return super.insertarServicio(codigo, nombre, tipo, minimoGramos, minimoCentavos,
						requiereAutorizacion, activo, orden);
			}
		};
		CatalogoService servicioTruco = new CatalogoService(truco,
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))));

		long id = servicioTruco.crear(new AltaServicio("Mantas", "POR_PIEZA", "0", "0", "", "",
				""), administrador());

		Servicio creado = truco.porId(id).orElseThrow();
		assertThat(creado.codigo()).isEqualTo("MANTAS_2");
		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("SERVICIO_CREADO");
			assertThat(evento.despues()).contains("\"codigo\":\"MANTAS_2\"");
		});
	}

	@Test
	void siSeAgotanLosIntentosDeCodigoSeLanzaConflictoEnEspanol() {
		CatalogoRepositoryFalso truco = new CatalogoRepositoryFalso() {
			@Override
			public boolean existeCodigo(String codigo) {
				return false;
			}

			@Override
			public long insertarServicio(String codigo, String nombre, TipoCalculo tipo,
					long minimoGramos, long minimoCentavos, boolean requiereAutorizacion,
					boolean activo, int orden) {
				throw new DuplicateKeyException("código ya tomado: " + codigo);
			}
		};
		CatalogoService servicioTruco = new CatalogoService(truco,
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))));

		assertThatThrownBy(() -> servicioTruco.crear(
				new AltaServicio("Espejos", "POR_PIEZA", "0", "0", "", "", ""),
				administrador()))
			.isInstanceOf(ConflictoException.class)
			.hasMessageContaining("el código ya está en uso");

		assertThat(truco.todos()).isEmpty();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	// ---------------------------------------------------------------- apoyo

	private static AltaServicio altaConNombre(String nombre) {
		return new AltaServicio(nombre, "POR_KG", "0", "0", "", "", "");
	}

	private static AltaServicio altaConTipo(String tipo) {
		return new AltaServicio("Lavado", tipo, "0", "0", "", "", "");
	}

	private static Usuario administrador() {
		return usuario(Rol.ADMINISTRADOR);
	}

	private static Usuario operador() {
		return usuario(Rol.OPERADOR);
	}

	private static Usuario usuario(Rol rol) {
		return new Usuario(7, "duenio", "hash", "Dueño", rol, true, AHORA, AHORA);
	}

}
