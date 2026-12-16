package com.lavacontrol.order;

import com.lavacontrol.catalogo.CatalogoService;
import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.clientes.ClienteService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.identity.UsuarioRepository;
import com.lavacontrol.identity.UsuarioService;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import com.lavacontrol.shared.Dinero;
import com.lavacontrol.shared.Reloj;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Pago en la captura y promoción de miércoles (Fase 2, ADR-060) contra
 * SQLite real: montos, cambio, saldo, rechazo sin consumir folio y la
 * promo solo con pago anticipado total en miércoles. Lunes 15/06/2026 y
 * miércoles 17/06/2026 a las 12:00 en America/Mexico_City.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PagoPromocionIntegracionTest {

	private static final String CLAVE = "clave-segura-12";
	private static final Instant LUNES = Instant.parse("2026-06-15T18:00:00Z");
	private static final Instant MIERCOLES = Instant.parse("2026-06-17T18:00:00Z");

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@MockitoBean
	private Reloj reloj;

	@Autowired
	private OrdenService ordenes;

	@Autowired
	private CatalogoService catalogo;

	@Autowired
	private ClienteService clientes;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private UsuarioService usuariosServicio;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private com.lavacontrol.audit.AuditoriaService auditoria;

	private long clienteId;

	@BeforeEach
	void preparar() {
		when(reloj.ahora()).thenReturn(LUNES);
		if (usuarios.contarTodos() == 0) {
			long adminId = usuariosServicio.crearPrimerAdmin("duenio", CLAVE, CLAVE, "Dueño");
			usuariosServicio.crear("operadora.uno", CLAVE, CLAVE, "Ana", Rol.OPERADOR, adminId);
		}
		if (clientes.coincidencias("5551234567").isEmpty()) {
			clienteId = clientes.crear("Cliente de Prueba", "5551234567", "", "", false,
					operador());
		}
		else {
			clienteId = clientes.coincidencias("5551234567").get(0).id();
		}
	}

	@Test
	void sinPagoElSaldoEsElTotal() {
		String folio = ordenes.crear(clienteId, lavado(), null, null, operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.total().centavos()).isEqualTo(12400);
		assertThat(orden.anticipo().centavos()).isZero();
		assertThat(orden.saldo().centavos()).isEqualTo(12400);
		assertThat(ordenes.pagosDe(folio, operador())).isEmpty();
	}

	@Test
	void efectivoParcialGuardaAnticipoCambioYSaldo() {
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(6000));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		// Rediseño: lo recibido en efectivo ES el anticipo aplicado.
		assertThat(orden.anticipo().centavos()).isEqualTo(6000);
		assertThat(orden.saldo().centavos()).isEqualTo(6400);
		assertThat(ordenes.pagosDe(folio, operador())).singleElement().satisfies(p -> {
			assertThat(p.monto().centavos()).isEqualTo(6000);
			assertThat(p.metodo()).isEqualTo(MetodoPago.EFECTIVO);
			assertThat(p.recibido().centavos()).isEqualTo(6000);
			assertThat(p.cambio().centavos()).isZero();
		});
	}

	@Test
	void tarjetaTotalDejaSaldoCero() {
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.TARJETA, null);
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.saldo().centavos()).isZero();
		assertThat(ordenes.pagosDe(folio, operador())).singleElement().satisfies(p -> {
			assertThat(p.referencia()).isNull();
			assertThat(p.recibido()).isNull();
			assertThat(p.cambio()).isNull();
		});
	}

	@Test
	void recibidoMayorQueElTotalAplicaElTotalYDevuelveCambio() {
		String primero = crearBasica();
		int numeroPrimero = numeroDe(primero);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(20000));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(numeroDe(folio)).isEqualTo(numeroPrimero + 1);
		assertThat(orden.anticipo().centavos()).isEqualTo(12400);
		assertThat(orden.saldo().centavos()).isZero();
		assertThat(ordenes.pagosDe(folio, operador())).singleElement()
			.satisfies(p -> assertThat(p.cambio().centavos()).isEqualTo(7600));
	}

	@Test
	void recibidoMenorQueElTotalQuedaComoAnticipoParcial() {
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(4000));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.anticipo().centavos()).isEqualTo(4000);
		assertThat(orden.saldo().centavos()).isEqualTo(8400);
		assertThat(ordenes.pagosDe(folio, operador())).singleElement()
			.satisfies(p -> assertThat(p.cambio().centavos()).isZero());
	}

	@Test
	void promoMiercolesEfectivoTotalAplicaAhorroYCambio() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		// Total con promo: 12400 − (2000−1800)×6200/1000 = 11160.
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(12000));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.promocionId()).isNotNull();
		assertThat(orden.ahorro().centavos()).isEqualTo(1240);
		assertThat(orden.total().centavos()).isEqualTo(11160);
		assertThat(orden.saldo().centavos()).isZero();
		assertThat(orden.items().get(0).promocionAplicada()).isTrue();
		assertThat(orden.items().get(0).ahorroPromocion().centavos()).isEqualTo(1240);
		assertThat(ordenes.pagosDe(folio, operador())).singleElement()
			.satisfies(p -> assertThat(p.cambio().centavos()).isEqualTo(840));
	}

	@Test
	void promoMiercolesTarjetaNoAplica() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.TARJETA, null);
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.promocionId()).isNull();
		assertThat(orden.ahorro().centavos()).isZero();
		assertThat(orden.total().centavos()).isEqualTo(12400);
	}

	@Test
	void promoMiercolesSinPagoTotalNoAplica() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado parcial = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(5000));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, parcial,
				operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.promocionId()).isNull();
		assertThat(orden.ahorro().centavos()).isZero();
		assertThat(orden.total().centavos()).isEqualTo(12400);
		assertThat(orden.saldo().centavos()).isEqualTo(7400);
	}

	@Test
	void promoNoAplicaFueraDeMiercolesNiAExpress() {
		// Lunes con pago total en efectivo: sin promo.
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String lunes = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		assertThat(ordenes.porFolio(lunes, operador()).promocionId()).isNull();

		// Miércoles con express pagado total: express nunca entra.
		when(reloj.ahora()).thenReturn(MIERCOLES);
		Servicio express = servicio("EXPRESS");
		List<LineaSolicitada> lineas = List.of(new LineaSolicitada(express.id(),
				variante(express, "Normal").id(), 1, 6200, 2, "Lavado express 6.2 kg"));
		PagoSolicitado pagoExpress = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(18600));
		String miercoles = ordenes.crear(clienteId, lineas, null, null, null, null,
				pagoExpress, operador());
		Orden ordenExpress = ordenes.porFolio(miercoles, operador());
		assertThat(ordenExpress.promocionId()).isNull();
		assertThat(ordenExpress.total().centavos()).isEqualTo(18600);
	}

	@Test
	void registrarPagoPosteriorBajaElSaldoYNoPermiteExcederlo() {
		String folio = crearBasica();
		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(5000)), operador());
		Orden trasPrimero = ordenes.porFolio(folio, operador());
		assertThat(trasPrimero.anticipo().centavos()).isEqualTo(5000);
		assertThat(trasPrimero.saldo().centavos()).isEqualTo(7400);

		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.TRANSFERENCIA, new Dinero(7401)),
				operador()))
			.hasMessageContaining("no puede superar el saldo");
		assertThat(ordenes.porFolio(folio, operador()).saldo().centavos()).isEqualTo(7400);

		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TRANSFERENCIA, new Dinero(7400)), operador());
		Orden pagada = ordenes.porFolio(folio, operador());
		assertThat(pagada.saldo().centavos()).isZero();
		assertThat(pagada.anticipo().centavos()).isEqualTo(12400);
		assertThat(ordenes.pagosDe(folio, operador())).hasSize(2);
	}

	@Test
	void editarBajandoElTotalBajoLoPagadoSeRechaza() {
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.TARJETA, null);
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Servicio lavadoSvc = servicio("LAVADO");
		List<LineaSolicitada> masBaratas = List.of(new LineaSolicitada(lavadoSvc.id(),
				variante(lavadoSvc, "Normal").id(), 1, 5000, 1, "Lavado de ropa 5 kg"));
		assertThatThrownBy(() -> ordenes.editar(folio, masBaratas, null, null, null,
				operador()))
			.hasMessageContaining("menor que lo ya pagado");
		Orden intacta = ordenes.porFolio(folio, operador());
		assertThat(intacta.total().centavos()).isEqualTo(12400);
		assertThat(intacta.anticipo().centavos()).isEqualTo(12400);
	}

	@Test
	void promoYaAplicadaSeConservaAlEditarSinPagoNuevo() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		// Editar el mismo miércoles sin pago nuevo: la promo del alta se conserva.
		Orden editada = ordenes.editar(folio, lavado(), null, null, null, operador());
		assertThat(editada.promocionId()).isNotNull();
		assertThat(editada.ahorro().centavos()).isEqualTo(1240);
		assertThat(editada.total().centavos()).isEqualTo(11160);
		assertThat(editada.anticipo().centavos()).isEqualTo(11160);
	}

	@Test
	void promoSinPagoAnticipadoAplicaElJueves() {
		jdbc.sql("""
				INSERT INTO promocion (nombre, dia_semana, servicio_id,
				    precio_promocional_kg_centavos, requiere_pago_anticipado,
				    vigente_desde, vigente_hasta, activo)
				SELECT 'Jueves prueba', 4, id, 1800, 0, '2026-01-01', NULL, 1
				FROM servicio WHERE codigo = 'LAVADO'
				""").update();
		try {
			// Jueves 18/06/2026 sin pago: la fila no exige anticipo.
			when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
			String folio = ordenes.crear(clienteId, lavado(), null, null, operador());
			Orden orden = ordenes.porFolio(folio, operador());
			assertThat(orden.ahorro().centavos()).isEqualTo(1240);
			assertThat(orden.total().centavos()).isEqualTo(11160);
			assertThat(orden.saldo().centavos()).isEqualTo(11160);
		}
		finally {
			// Se desactiva (la orden creada la referencia por FK).
			jdbc.sql("UPDATE promocion SET activo = 0 WHERE nombre = 'Jueves prueba'")
				.update();
			when(reloj.ahora()).thenReturn(LUNES);
		}
	}

	@Test
	void pagoSinMetodoSinRecibidoONegativoSeRechaza() {
		assertThatThrownBy(() -> ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(null, new Dinero(1000)), operador()))
			.hasMessageContaining("Elija el método de pago");
		String folio = crearBasica();
		// En el registro posterior el efectivo sí exige monto recibido.
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.EFECTIVO, null), operador()))
			.hasMessageContaining("Escriba el monto recibido");
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(-100)),
				operador()))
			.hasMessageContaining("no puede ser negativo");
	}

	@Test
	void promoDelMiercolesSeConservaAlEditarElJuevesSinPagoNuevo() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Orden creada = ordenes.porFolio(folio, operador());
		assertThat(creada.promocionId()).isNotNull();

		// Jueves: la promo de miércoles ya aplicada se conserva al editar.
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
		Orden editada = ordenes.editar(folio, lavado(), null, null, null, operador());
		assertThat(editada.promocionId()).isEqualTo(creada.promocionId());
		assertThat(editada.ahorro().centavos()).isEqualTo(1240);
		assertThat(editada.total().centavos()).isEqualTo(11160);
		assertThat(editada.anticipo().centavos()).isEqualTo(11160);
		assertThat(editada.saldo().centavos()).isZero();
		assertThat(editada.items().get(0).promocionAplicada()).isTrue();
	}

	@Test
	void promoPersistidaSeLimpiaSiYaNoQuedaLineaCalificable() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
		Servicio tenis = servicio("TENIS");
		// Al editar solo queda una línea no calificable: la promo se limpia
		// (el pago previo de 11160 supera el nuevo total de tenis 10000, así
		// que primero se baja el pago no aplica: se verifica vía otra orden).
		String otra = ordenes.crear(clienteId, lavado(), null, null, operador());
		Orden editada = ordenes.editar(otra,
				List.of(new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 1, 0, 1,
						"Tenis Único x 1")),
				null, null, null, operador());
		assertThat(editada.promocionId()).isNull();
		assertThat(editada.ahorro().centavos()).isZero();
		// La orden con promo no se tocó en esta prueba.
		assertThat(ordenes.porFolio(folio, operador()).promocionId()).isNotNull();
	}

	@Test
	void promoConFilaInactivaConservaElAhorroPersistidoTalCual() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		Usuario admin = usuarios.porUsername("duenio").orElseThrow();
		Servicio lavadoSvc = servicio("LAVADO");
		long varianteId = variante(lavadoSvc, "Normal").id();
		try {
			// Fila inactiva + precio del lavado distinto: no se recalcula a la baja.
			jdbc.sql("UPDATE promocion SET activo = 0 WHERE id = (SELECT promocion_id FROM orden WHERE folio = :folio)")
				.param("folio", folio).update();
			catalogo.editarVariante(varianteId, "Normal", "1900", "", admin);
			when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
			// Con 10 kg el recálculo daría (1900−1800)×10 = 1000; se conserva 1240.
			List<LineaSolicitada> diezKg = List.of(new LineaSolicitada(lavadoSvc.id(),
					varianteId, 1, 10000, 1, "Lavado de ropa 10 kg"));
			Orden editada = ordenes.editar(folio, diezKg, null, null, null, operador());
			assertThat(editada.promocionId()).isNotNull();
			assertThat(editada.ahorro().centavos()).isEqualTo(1240);
			assertThat(editada.total().centavos()).isEqualTo(17760);
		}
		finally {
			try {
				catalogo.editarVariante(varianteId, "Normal", "2000", "", admin);
			}
			finally {
				jdbc.sql("UPDATE promocion SET activo = 1 WHERE nombre = 'Miércoles $18/kg'")
					.update();
				when(reloj.ahora()).thenReturn(LUNES);
			}
		}
	}

	@Test
	void registrarPagoEnTerminalesSeRechazaSinPersistir() {
		String cancelada = crearBasica();
		ordenes.cambiarEstado(cancelada, EstadoOrden.CANCELADA, "motivo de prueba",
				usuarios.porUsername("duenio").orElseThrow());
		long pagosAntes = contar("SELECT COUNT(*) FROM pago");
		assertThatThrownBy(() -> ordenes.registrarPago(cancelada,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(1000)),
				operador()))
			.hasMessageContaining("cancelada");
		assertThat(ordenes.pagosDe(cancelada, operador())).isEmpty();

		String entregada = ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.TARJETA, null),
				operador());
		ordenes.cambiarEstado(entregada, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(entregada, EstadoOrden.LISTA, null, operador());
		ordenes.cambiarEstado(entregada, EstadoOrden.ENTREGADA, null, operador());
		assertThatThrownBy(() -> ordenes.registrarPago(entregada,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(1000)),
				operador()))
			.hasMessageContaining("entregada");
		assertThat(contar("SELECT COUNT(*) FROM pago")).isEqualTo(pagosAntes + 1);
	}

	private long contar(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

	@Test
	void promoJuevesRecalculaSoloLaLineaCalificableEnEdicionMixta() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
		Servicio lavadoSvc = servicio("LAVADO");
		Servicio tenis = servicio("TENIS");
		Orden editada = ordenes.editar(folio, List.of(
				new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 1, 0, 1,
						"Tenis Único x 1"),
				new LineaSolicitada(lavadoSvc.id(), variante(lavadoSvc, "Normal").id(), 1,
						10000, 1, "Lavado de ropa 10 kg")),
				null, null, null, operador());
		// Solo la línea de lavado recalca: (2000−1800)×10000/1000 = 2000.
		assertThat(editada.promocionId()).isNotNull();
		assertThat(editada.ahorro().centavos()).isEqualTo(2000);
		assertThat(editada.total().centavos()).isEqualTo(28000);
		assertThat(editada.items().get(0).promocionAplicada()).isFalse();
		assertThat(editada.items().get(1).promocionAplicada()).isTrue();
	}

	@Test
	void editarPromoQuitantoElLavadoRechazaPorAnticipoYSinPromo() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		PagoSolicitado pago = new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160));
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null, pago,
				operador());
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
		Servicio tenis = servicio("TENIS");
		assertThatThrownBy(() -> ordenes.editar(folio,
				List.of(new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 1, 0, 1,
						"Tenis Único x 1")),
				null, null, null, operador()))
			.hasMessageContaining("menor que lo ya pagado");
		assertThat(ordenes.porFolio(folio, operador()).promocionId()).isNotNull();
	}

	@Test
	void sinDiferenciaConPrecioPromoNoHayAhorro() {
		Usuario admin = usuarios.porUsername("duenio").orElseThrow();
		Servicio lavadoSvc = servicio("LAVADO");
		long varianteId = variante(lavadoSvc, "Normal").id();
		try {
			catalogo.editarVariante(varianteId, "Normal", "1800", "", admin);
			when(reloj.ahora()).thenReturn(MIERCOLES);
			String folio = ordenes.crear(clienteId, lavado(), null, null, operador());
			Orden orden = ordenes.porFolio(folio, operador());
			assertThat(orden.promocionId()).isNull();
			assertThat(orden.ahorro().centavos()).isZero();
		}
		finally {
			catalogo.editarVariante(varianteId, "Normal", "2000", "", admin);
			when(reloj.ahora()).thenReturn(LUNES);
		}
	}

	@Test
	void registrarPagoSinMontoSeRechaza() {
		String folio = crearBasica();
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.EFECTIVO, Dinero.CERO),
				operador()))
			.hasMessageContaining("Escriba el monto recibido");
	}

	@Test
	void fechaPorDefectoMananaSaltandoDomingoYReglaMiercoles15h() {
		// Fechas aisladas de la prueba de capacidad (15/12 y 22/12 ya usados).
		// Martes 29/12 10:00 → miércoles 30 (mañana).
		when(reloj.ahora()).thenReturn(Instant.parse("2026-12-29T16:00:00Z"));
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2026-12-30");
		// Sábado 02/01 → mañana domingo se salta al lunes 04.
		when(reloj.ahora()).thenReturn(Instant.parse("2027-01-02T16:00:00Z"));
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2027-01-04");
		// Miércoles 30/12 14:59 → jueves 31 (mañana normal).
		when(reloj.ahora()).thenReturn(Instant.parse("2026-12-30T20:59:00Z"));
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2026-12-31");
		// Miércoles 15:00 → viernes 01/01 (hoy+2).
		when(reloj.ahora()).thenReturn(Instant.parse("2026-12-30T21:00:00Z"));
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2027-01-01");
	}

	@Test
	void fechaPorDefectoConMasDeSieteOrdenesVivasDeLavadoPasaAHoyMasDos() {
		when(reloj.ahora()).thenReturn(Instant.parse("2026-12-15T16:00:00Z"));
		for (int i = 0; i < 7; i++) {
			crearBasica();
		}
		// 7 exactas: mañana.
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2026-12-16");
		// La octava viva de lavado hoy dispara hoy+2.
		crearBasica();
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2026-12-17");
	}

	@Test
	void fechaPorDefectoLasOrdenesSinLavadoHoyNoCuentanParaCapacidad() {
		when(reloj.ahora()).thenReturn(Instant.parse("2026-12-22T16:00:00Z"));
		Servicio costura = servicio("COSTURA");
		for (int i = 0; i < 8; i++) {
			ordenes.crear(clienteId,
					List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Ajuste de falda",
							null, 15000)),
					null, null, operador());
		}
		// Martes 22 con 8 de costura hoy: sigue siendo mañana (23).
		assertThat(ordenes.fechaEntregaPorDefecto().toString()).isEqualTo("2026-12-23");
	}

	@Test
	void registrarEfectivoPorEncimaDelSaldoAplicaElSaldoYCalculaCambio() {
		String folio = crearBasica();
		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.EFECTIVO,
				new Dinero(20000)), operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.anticipo().centavos()).isEqualTo(12400);
		assertThat(orden.saldo().centavos()).isZero();
		assertThat(ordenes.pagosDe(folio, operador())).singleElement()
			.satisfies(p -> assertThat(p.cambio().centavos()).isEqualTo(7600));
	}

	@Test
	void promoMiercolesTransferenciaTotalTambienAplica() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.TRANSFERENCIA, null), operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.ahorro().centavos()).isEqualTo(1240);
		assertThat(orden.total().centavos()).isEqualTo(11160);
		assertThat(orden.saldo().centavos()).isZero();
	}

	@Test
	void recibidoNegativoEnCapturaSeRechaza() {
		assertThatThrownBy(() -> ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(-100)), operador()))
			.hasMessageContaining("no puede ser negativo");
	}

	@Test
	void registrarTarjetaSinMontoYConMetodoNuloSeRechaza() {
		String folio = crearBasica();
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.TARJETA, null), operador()))
			.hasMessageContaining("Escriba el monto a aplicar");
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(null, new Dinero(1000)), operador()))
			.hasMessageContaining("Elija el método de pago");
	}

	@Test
	void promoIntactaSinLineaCalificableSeLimpiaAlEditar() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160)), operador());
		try {
			jdbc.sql("UPDATE promocion SET activo = 0 WHERE id = "
					+ "(SELECT promocion_id FROM orden WHERE folio = :folio)")
				.param("folio", folio).update();
			when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
			Servicio tenis = servicio("TENIS");
			// Sin línea calificable la ruta intacta devuelve sin promo y el
			// anticipo previo mayor que el nuevo total rechaza el guardado.
			assertThatThrownBy(() -> ordenes.editar(folio,
					List.of(new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 1, 0,
							1, "Tenis Único x 1")),
					null, null, null, operador()))
				.hasMessageContaining("menor que lo ya pagado");
			assertThat(ordenes.porFolio(folio, operador()).promocionId()).isNotNull();
		}
		finally {
			jdbc.sql("UPDATE promocion SET activo = 1 WHERE nombre = 'Miércoles $18/kg'")
				.update();
			when(reloj.ahora()).thenReturn(LUNES);
		}
	}

	@Test
	void editarOrdenPagadaConIntencionDePagoNoRegistraPagoNuevo() {
		when(reloj.ahora()).thenReturn(MIERCOLES);
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(11160)), operador());
		when(reloj.ahora()).thenReturn(Instant.parse("2026-06-18T18:00:00Z"));
		Orden editada = ordenes.editar(folio, lavado(), null, null,
				new PagoSolicitado(MetodoPago.TARJETA, null), operador());
		assertThat(editada.anticipo().centavos()).isEqualTo(11160);
		assertThat(editada.saldo().centavos()).isZero();
		assertThat(ordenes.pagosDe(folio, operador())).hasSize(1);
		Orden editada2 = ordenes.editar(folio, lavado(), null, null,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(1000)), operador());
		assertThat(editada2.anticipo().centavos()).isEqualTo(11160);
		assertThat(ordenes.pagosDe(folio, operador())).hasSize(1);
	}

	@Test
	void pagoPosteriorSobreSaldoCeroSeRechazaSinPersistirNiAuditar() {
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.TARJETA, null), operador());
		long pagosAntes = contar("SELECT COUNT(*) FROM pago");
		long auditoriaAntes = contar(
				"SELECT COUNT(*) FROM evento_auditoria WHERE accion = 'PAGO_REGISTRADO'");
		// Efectivo con recibido > 0 sobre saldo 0: rechazo limpio, sin CHECK ni 500.
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.EFECTIVO, new Dinero(1000)), operador()))
			.hasMessageContaining("La orden ya está pagada.");
		assertThatThrownBy(() -> ordenes.registrarPago(folio,
				new PagoSolicitado(MetodoPago.TARJETA, new Dinero(1000)), operador()))
			.hasMessageContaining("La orden ya está pagada.");
		assertThat(contar("SELECT COUNT(*) FROM pago")).isEqualTo(pagosAntes);
		assertThat(contar(
				"SELECT COUNT(*) FROM evento_auditoria WHERE accion = 'PAGO_REGISTRADO'"))
			.isEqualTo(auditoriaAntes);
		assertThat(ordenes.pagosDe(folio, operador())).hasSize(1);
	}

	@Test
	void avanzarItemSecuenciaYSincronizaLaOrden() {
		Servicio tenis = servicio("TENIS");
		String folio = ordenes.crear(clienteId, List.of(
				new LineaSolicitada(servicio("LAVADO").id(),
						variante(servicio("LAVADO"), "Normal").id(), 1, 6200, 2,
						"Lavado de ropa 6.2 kg"),
				new LineaSolicitada(tenis.id(), variante(tenis, "Único").id(), 1, 0, 1,
						"Tenis Único x 1")),
				null, null, operador());
		assertThat(ordenes.porFolio(folio, operador()).items())
			.allMatch(i -> i.estado() == EstadoServicio.RECIBIDO);

		ordenes.avanzarItem(folio, 1, operador());
		Orden trasPrimero = ordenes.porFolio(folio, operador());
		assertThat(trasPrimero.items().get(0).estado()).isEqualTo(EstadoServicio.EN_PROCESO);
		assertThat(trasPrimero.estado()).isEqualTo(EstadoOrden.EN_PROCESO);

		ordenes.avanzarItem(folio, 1, operador());
		ordenes.avanzarItem(folio, 2, operador());
		ordenes.avanzarItem(folio, 2, operador());
		Orden lista = ordenes.porFolio(folio, operador());
		assertThat(lista.estado()).isEqualTo(EstadoOrden.LISTA);
		assertThat(lista.completadoAt()).isNotNull();

		// Entregar un servicio con saldo pendiente se bloquea.
		assertThatThrownBy(() -> ordenes.avanzarItem(folio, 1, operador()))
			.hasMessageContaining("saldo pendiente");
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).estado())
			.isEqualTo(EstadoServicio.COMPLETADO);

		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TARJETA,
				new Dinero(ordenes.porFolio(folio, operador()).saldo().centavos())),
				operador());
		ordenes.avanzarItem(folio, 1, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.LISTA);
		ordenes.avanzarItem(folio, 2, operador());
		Orden entregada = ordenes.porFolio(folio, operador());
		assertThat(entregada.estado()).isEqualTo(EstadoOrden.ENTREGADA);
		assertThat(entregada.items()).allMatch(i -> i.estado() == EstadoServicio.ENTREGADO);
		long servicios = jdbc.sql(
				"SELECT COUNT(*) FROM evento_auditoria WHERE accion = 'SERVICIO_ESTADO' "
						+ "AND entidad_id = :folio")
			.param("folio", folio).query(Long.class).single();
		assertThat(servicios).isEqualTo(6);
	}

	@Test
	void avanzarTodosAvanzaUnPasoCadaServicio() {
		String folio = crearBasica();
		ordenes.avanzarTodos(folio, operador());
		Orden orden = ordenes.porFolio(folio, operador());
		assertThat(orden.items().get(0).estado()).isEqualTo(EstadoServicio.EN_PROCESO);
		assertThat(orden.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
	}

	@Test
	void itemsDeOrdenCanceladaNoAvanzan() {
		String folio = crearBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.CANCELADA, "motivo de prueba",
				usuarios.porUsername("duenio").orElseThrow());
		assertThatThrownBy(() -> ordenes.avanzarItem(folio, 1, operador()))
			.hasMessageContaining("cancelada");
		assertThatThrownBy(() -> ordenes.avanzarTodos(folio, operador()))
			.hasMessageContaining("cancelada");
	}

	@Test
	void almacenamientoSePersisteAlEntregarSePagaYSeEntrega() {
		String folio = crearBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		// El atajo sincroniza los ítems a COMPLETADO.
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).estado())
			.isEqualTo(EstadoServicio.COMPLETADO);
		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TARJETA,
				new Dinero(12400)), operador());
		// 16 días después del completado: 1 día cobrable ($2.00).
		when(reloj.ahora()).thenReturn(LUNES.plusSeconds(15L * 24 * 3600));
		assertThatThrownBy(() -> ordenes.avanzarItem(folio, 1, operador()))
			.hasMessageContaining("saldo pendiente de $2.00");
		Orden bloqueada = ordenes.porFolio(folio, operador());
		assertThat(bloqueada.almacenamiento().centavos()).isEqualTo(200);
		assertThat(bloqueada.almacenamientoDias()).isEqualTo(1);
		assertThat(bloqueada.saldo().centavos()).isEqualTo(200);

		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.EFECTIVO,
				new Dinero(200)), operador());
		ordenes.avanzarItem(folio, 1, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.ENTREGADA);
	}

	@Test
	void cancelarAlmacenamientoSoloAdminConAuditoria() {
		String folio = crearBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TARJETA,
				new Dinero(12400)), operador());
		when(reloj.ahora()).thenReturn(LUNES.plusSeconds(20L * 24 * 3600));
		// Persiste el cargo con un intento de entrega y luego se cancela.
		assertThatThrownBy(() -> ordenes.avanzarItem(folio, 1, operador()))
			.hasMessageContaining("saldo pendiente");
		assertThatThrownBy(() -> ordenes.cancelarAlmacenamiento(folio, operador()))
			.isInstanceOf(com.lavacontrol.shared.AccesoDenegadoException.class);
		long antes = jdbc.sql("SELECT COUNT(*) FROM evento_auditoria "
				+ "WHERE accion = 'ALMACENAMIENTO_CANCELADO' AND entidad_id = :folio")
			.param("folio", folio).query(Long.class).single();
		ordenes.cancelarAlmacenamiento(folio,
				usuarios.porUsername("duenio").orElseThrow());
		Orden cancelado = ordenes.porFolio(folio, operador());
		assertThat(cancelado.almacenamientoCancelado()).isTrue();
		assertThat(cancelado.almacenamiento().centavos()).isZero();
		assertThat(cancelado.saldo().centavos()).isZero();
		assertThat(jdbc.sql("SELECT COUNT(*) FROM evento_auditoria "
				+ "WHERE accion = 'ALMACENAMIENTO_CANCELADO' AND entidad_id = :folio")
			.param("folio", folio).query(Long.class).single()).isEqualTo(antes + 1);
	}

	@Test
	void recorridoCompletoHistorialAvanzarTodosYAlmacenamiento() {
		Usuario admin = usuarios.porUsername("duenio").orElseThrow();
		String folio = crearBasica();
		// Edición primero (evento ORDEN_EDITADA en el historial; al editar
		// las líneas se recrean en RECIBIDO).
		ordenes.editar(folio, lavado(), null, null, null, operador());
		ordenes.avanzarTodos(folio, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.EN_PROCESO);
		ordenes.avanzarTodos(folio, operador());
		Orden lista = ordenes.porFolio(folio, operador());
		assertThat(lista.estado()).isEqualTo(EstadoOrden.LISTA);
		assertThat(lista.completadoAt()).isNotNull();

		// Todos: el paso a ENTREGADO con saldo se rechaza sin avanzar ninguno.
		assertThatThrownBy(() -> ordenes.avanzarTodos(folio, operador()))
			.hasMessageContaining("saldo pendiente");
		assertThat(ordenes.porFolio(folio, operador()).items().get(0).estado())
			.isEqualTo(EstadoServicio.COMPLETADO);

		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TARJETA,
				new Dinero(12400)), operador());
		// 20 días tras completar: el cargo se persiste al intentar avanzar.
		when(reloj.ahora()).thenReturn(LUNES.plusSeconds(20L * 24 * 3600));
		assertThatThrownBy(() -> ordenes.avanzarTodos(folio, operador()))
			.hasMessageContaining("saldo pendiente de $12.00");
		Orden conCargo = ordenes.porFolio(folio, operador());
		assertThat(conCargo.almacenamientoDias()).isEqualTo(6);
		assertThat(conCargo.saldo().centavos()).isEqualTo(1200);
		// Persistir de nuevo el mismo día no duplica el cargo.
		ordenes.persistirCargoAlmacenamiento(folio, operador());
		assertThat(ordenes.porFolio(folio, operador()).saldo().centavos()).isEqualTo(1200);

		// Cancelar: operador no, admin sí; la segunda vez ya está cancelado.
		assertThatThrownBy(() -> ordenes.cancelarAlmacenamiento(folio, operador()))
			.isInstanceOf(com.lavacontrol.shared.AccesoDenegadoException.class);
		ordenes.cancelarAlmacenamiento(folio, admin);
		assertThat(ordenes.porFolio(folio, operador()).saldo().centavos()).isZero();
		assertThatThrownBy(() -> ordenes.cancelarAlmacenamiento(folio, admin))
			.hasMessageContaining("ya está cancelado");

		ordenes.avanzarTodos(folio, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.ENTREGADA);
		// Ya entregado: avanzar todos de nuevo es un no-op seguro.
		ordenes.avanzarTodos(folio, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.ENTREGADA);
		// Una reimpresión posterior también queda en el historial.
		ordenes.reimprimirTicket(folio, com.lavacontrol.ticket.TicketCopy.CLIENTE, operador());

		// Costura rechazada y autorizada también quedan en su historial.
		Servicio costura = servicio("COSTURA");
		String conCostura = ordenes.crear(clienteId,
				List.of(new LineaSolicitada(costura.id(), null, 1, 0, 1, "Ajuste de falda",
						null, 15000)),
				null, null, operador());
		ordenes.rechazarCostura(conCostura, 1, "motivo de prueba", admin);
		ordenes.autorizarCostura(conCostura, 1, admin);

		List<OrdenService.EventoHistorial> historial = ordenes.historial(folio, operador());
		assertThat(historial.stream().map(OrdenService.EventoHistorial::titulo))
			.contains("Cargo de almacenamiento", "Almacenamiento cancelado",
					"Pago registrado", "Estado de servicio", "Cambio de estado",
					"Orden editada", "Orden creada", "Ticket");
		assertThat(historial.stream().map(OrdenService.EventoHistorial::resumen).toList())
			.anySatisfy(r -> assertThat(r).contains("Ticket Cliente reimpreso"))
			.anySatisfy(r -> assertThat(r).contains("días = $12.00"))
			.anySatisfy(r -> assertThat(r).contains("Línea 1"))
			.anySatisfy(r -> assertThat(r).contains("Recibida → En proceso"));
		List<OrdenService.EventoHistorial> historialCostura =
				ordenes.historial(conCostura, operador());
		assertThat(historialCostura.stream().map(OrdenService.EventoHistorial::titulo))
			.contains("Costura rechazada", "Costura autorizada");
	}

	@Test
	void cancelarAlmacenamientoSinCargoSeRechaza() {
		String folio = crearBasica();
		assertThatThrownBy(() -> ordenes.cancelarAlmacenamiento(folio,
				usuarios.porUsername("duenio").orElseThrow()))
			.hasMessageContaining("No hay cargo de almacenamiento");
	}

	@Test
	void reprocesoVuelveLosCompletadosAEnProceso() {
		String folio = crearBasica();
		ordenes.avanzarTodos(folio, operador());
		ordenes.avanzarTodos(folio, operador());
		assertThat(ordenes.porFolio(folio, operador()).estado())
			.isEqualTo(EstadoOrden.LISTA);
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null,
				usuarios.porUsername("duenio").orElseThrow());
		Orden reprocesada = ordenes.porFolio(folio, operador());
		assertThat(reprocesada.estado()).isEqualTo(EstadoOrden.EN_PROCESO);
		assertThat(reprocesada.items().get(0).estado())
			.isEqualTo(EstadoServicio.EN_PROCESO);
	}

	@Test
	void intencionEfectivoSinRecibidoEsSinPagoYRegistrarNuloExigeMetodo() {
		String folio = ordenes.crear(clienteId, lavado(), null, null, null, null,
				new PagoSolicitado(MetodoPago.EFECTIVO, null), operador());
		assertThat(ordenes.porFolio(folio, operador()).anticipo().centavos()).isZero();
		assertThat(ordenes.pagosDe(folio, operador())).isEmpty();
		assertThatThrownBy(() -> ordenes.registrarPago(folio, null, operador()))
			.hasMessageContaining("Elija el método de pago");
	}

	@Test
	void historialMuestraTicketFallidoEnLlano() {
		String folio = crearBasica();
		jdbc.sql("""
				INSERT INTO evento_auditoria
				  (entidad, entidad_id, accion, actor_id, ocurrido_at, antes, despues,
				   hash_anterior, hash_actual)
				VALUES ('TICKET', :folio, 'TICKET_FALLIDO', :actor, 123, 'null', :despues, 'x', 'y')
				""")
			.param("folio", folio)
			.param("actor", operador().id())
			.param("despues", "{\"copia\":\"CLIENTE\",\"estado\":\"FALLIDO\"}")
			.update();
		List<OrdenService.EventoHistorial> historial = ordenes.historial(folio, operador());
		assertThat(historial.stream().map(OrdenService.EventoHistorial::resumen).toList())
			.anySatisfy(r -> assertThat(r).contains("Ticket Cliente fallido"));
	}

	@Test
	void elHistorialNoSeTruncaPorEventosAjenosPosteriores() {
		String folio = crearBasica();
		// Más de 200 eventos ajenos posteriores (la truncación global vieja
		// —buscar 200 globales y filtrar en memoria— los ocultaba).
		for (int i = 0; i < 210; i++) {
			auditoria.registrar("ORDEN", "LAV-2026-999999", "ORDEN_CREADA",
					operador().id(), null, java.util.Map.of("total_centavos", 1L));
		}
		List<OrdenService.EventoHistorial> historial = ordenes.historial(folio, operador());
		assertThat(historial.stream().map(OrdenService.EventoHistorial::titulo))
			.contains("Orden creada");
		assertThat(historial.stream().map(OrdenService.EventoHistorial::resumen).toList())
			.anySatisfy(r -> assertThat(r).contains("Total $124.00"));
	}

	@Test
	void editarTrasReprocesoConservaElCargoPersistido() {
		Usuario admin = usuarios.porUsername("duenio").orElseThrow();
		String folio = crearBasica();
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, operador());
		ordenes.cambiarEstado(folio, EstadoOrden.LISTA, null, operador());
		ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TARJETA,
				new Dinero(12400)), operador());
		// Cargo persistido al intentar entregar 20 días después (6 × $2).
		when(reloj.ahora()).thenReturn(LUNES.plusSeconds(20L * 24 * 3600));
		assertThatThrownBy(() -> ordenes.avanzarItem(folio, 1, operador()))
			.hasMessageContaining("saldo pendiente de $12.00");
		assertThat(ordenes.porFolio(folio, operador()).saldo().centavos()).isEqualTo(1200);

		// Reproceso admin y edición sin pago nuevo: el cargo se conserva.
		ordenes.cambiarEstado(folio, EstadoOrden.EN_PROCESO, null, admin);
		Orden editada = ordenes.editar(folio, lavado(), null, null, null, operador());
		assertThat(editada.almacenamiento().centavos()).isEqualTo(1200);
		assertThat(editada.almacenamientoDias()).isEqualTo(6);
		assertThat(editada.anticipo().centavos()).isEqualTo(12400);
		assertThat(editada.saldo().centavos()).isEqualTo(1200);
		assertThat(editada.total().centavos()).isEqualTo(12400);

		// Cancelar (admin): el cargo sale del saldo una sola vez.
		ordenes.cancelarAlmacenamiento(folio, admin);
		Orden cancelado = ordenes.porFolio(folio, operador());
		assertThat(cancelado.saldo().centavos()).isZero();
		assertThat(cancelado.almacenamiento().centavos()).isZero();
		assertThatThrownBy(() -> ordenes.cancelarAlmacenamiento(folio, admin))
			.hasMessageContaining("ya está cancelado");
	}

	@Test
	void elHistorialLimitaLaVistaACienEventosDeLaOrden() {
		String folio = crearBasica();
		for (int i = 0; i < 105; i++) {
			ordenes.registrarPago(folio, new PagoSolicitado(MetodoPago.TARJETA,
					new Dinero(1)), operador());
		}
		List<OrdenService.EventoHistorial> historial = ordenes.historial(folio, operador());
		assertThat(historial).hasSize(100);
		assertThat(historial.get(0).titulo()).isEqualTo("Pago registrado");
	}

	private String crearBasica() {
		return ordenes.crear(clienteId, lavado(), null, null, operador());
	}

	private List<LineaSolicitada> lavado() {
		Servicio lavado = servicio("LAVADO");
		return List.of(new LineaSolicitada(lavado.id(), variante(lavado, "Normal").id(), 1,
				6200, 2, "Lavado de ropa 6.2 kg"));
	}

	private Servicio servicio(String codigo) {
		return catalogo.todos().stream()
			.filter(s -> s.codigo().equals(codigo))
			.findFirst()
			.orElseThrow();
	}

	private static VarianteServicio variante(Servicio servicio, String nombre) {
		return servicio.variantes().stream()
			.filter(v -> v.nombre().equals(nombre))
			.findFirst()
			.orElseThrow();
	}

	private long contarOrdenes() {
		return jdbc.sql("SELECT COUNT(*) FROM orden").query(Long.class).single();
	}

	private static int numeroDe(String folio) {
		return Integer.parseInt(folio.substring(folio.lastIndexOf('-') + 1));
	}

	private Usuario operador() {
		return usuarios.porUsername("operadora.uno").orElseThrow();
	}

}
