package com.lavacontrol.order;

import com.lavacontrol.identity.Rol;
import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ReglaNegocioException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Máquina de estados de la orden (spec §9): todas las transiciones de la
 * tabla por rol, todas las inválidas —incluidas las que salen de los estados
 * terminales— y cada guarda (costura pendiente, orden sin líneas, saldo para
 * entregar y motivo de cancelación). Sin base ni reloj: es pura.
 */
class EstadoOrdenTest {

	/** Guardas con todo despejado: sin pendientes, con líneas, sin saldo. */
	private static final GuardasOrden LIBRES = new GuardasOrden(false, true, 0);

	// ------------------------------------------------- transiciones válidas

	@ParameterizedTest
	@CsvSource({ "RECIBIDA, EN_PROCESO, OPERADOR", "RECIBIDA, EN_PROCESO, ADMINISTRADOR",
			"EN_PROCESO, LISTA, OPERADOR", "EN_PROCESO, LISTA, ADMINISTRADOR",
			"LISTA, ENTREGADA, OPERADOR", "LISTA, ENTREGADA, ADMINISTRADOR",
			"LISTA, EN_PROCESO, ADMINISTRADOR", "RECIBIDA, CANCELADA, ADMINISTRADOR",
			"EN_PROCESO, CANCELADA, ADMINISTRADOR", "LISTA, CANCELADA, ADMINISTRADOR" })
	void lasTransicionesDeLaTablaSePermiten(EstadoOrden origen, EstadoOrden destino, Rol rol) {
		assertThatCode(() -> origen.exigirTransicion(destino, rol, "motivo", LIBRES))
			.doesNotThrowAnyException();
	}

	// ------------------------------------------------- transiciones inválidas

	@ParameterizedTest
	@CsvSource({ "RECIBIDA, RECIBIDA", "RECIBIDA, LISTA", "RECIBIDA, ENTREGADA",
			"EN_PROCESO, RECIBIDA", "EN_PROCESO, EN_PROCESO", "EN_PROCESO, ENTREGADA",
			"LISTA, RECIBIDA", "LISTA, LISTA" })
	void lasTransicionesFueraDeLaTablaSeRechazan(EstadoOrden origen, EstadoOrden destino) {
		assertThatThrownBy(
				() -> origen.exigirTransicion(destino, Rol.ADMINISTRADOR, "motivo", LIBRES))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no puede pasar");
	}

	@ParameterizedTest
	@CsvSource({ "ENTREGADA, RECIBIDA", "ENTREGADA, EN_PROCESO", "ENTREGADA, LISTA",
			"ENTREGADA, ENTREGADA", "ENTREGADA, CANCELADA", "CANCELADA, RECIBIDA",
			"CANCELADA, EN_PROCESO", "CANCELADA, LISTA", "CANCELADA, ENTREGADA",
			"CANCELADA, CANCELADA" })
	void desdeUnEstadoTerminalNingunaTransicionSePermite(EstadoOrden origen,
			EstadoOrden destino) {
		assertThatThrownBy(
				() -> origen.exigirTransicion(destino, Rol.ADMINISTRADOR, "motivo", LIBRES))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("terminal");
	}

	// ---------------------------------------------------------------- roles

	@Test
	void elOperadorNoCancelaNiReprocesa() {
		assertThatThrownBy(() -> EstadoOrden.RECIBIDA
			.exigirTransicion(EstadoOrden.CANCELADA, Rol.OPERADOR, "motivo", LIBRES))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("cancelar");
		assertThatThrownBy(() -> EstadoOrden.EN_PROCESO
			.exigirTransicion(EstadoOrden.CANCELADA, Rol.OPERADOR, "motivo", LIBRES))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("cancelar");
		assertThatThrownBy(() -> EstadoOrden.LISTA
			.exigirTransicion(EstadoOrden.CANCELADA, Rol.OPERADOR, "motivo", LIBRES))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("cancelar");
		assertThatThrownBy(() -> EstadoOrden.LISTA
			.exigirTransicion(EstadoOrden.EN_PROCESO, Rol.OPERADOR, "motivo", LIBRES))
			.isInstanceOf(AccesoDenegadoException.class)
			.hasMessageContaining("reproceso");
	}

	@ParameterizedTest
	@CsvSource({ "RECIBIDA, EN_PROCESO", "RECIBIDA, CANCELADA", "EN_PROCESO, LISTA",
			"EN_PROCESO, CANCELADA", "LISTA, ENTREGADA", "LISTA, EN_PROCESO",
			"LISTA, CANCELADA" })
	void elSoporteNoCambiaEstadosDeOrden(EstadoOrden origen, EstadoOrden destino) {
		assertThatThrownBy(
				() -> origen.exigirTransicion(destino, Rol.SOPORTE, "motivo", LIBRES))
			.isInstanceOf(AccesoDenegadoException.class);
	}

	// --------------------------------------------------------------- guardas

	@Test
	void avanzarAEnProcesoExigeNoTenerLineasPendientesDeAutorizacion() {
		GuardasOrden conPendientes = new GuardasOrden(true, true, 0);

		assertThatThrownBy(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.EN_PROCESO,
				Rol.OPERADOR, null, conPendientes))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("pendientes de autorización");
		assertThatCode(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.EN_PROCESO,
				Rol.OPERADOR, null, LIBRES))
			.doesNotThrowAnyException();
	}

	@Test
	void avanzarAListasExigeNoTenerLineasPendientesDeAutorizacion() {
		// §10.5: una orden con costura pendiente nunca se marca LISTA, aunque
		// ya haya pasado a EN_PROCESO.
		GuardasOrden conPendientes = new GuardasOrden(true, true, 0);

		assertThatThrownBy(() -> EstadoOrden.EN_PROCESO.exigirTransicion(EstadoOrden.LISTA,
				Rol.OPERADOR, null, conPendientes))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("pendientes de autorización")
			.hasMessageContaining("LISTA");
		assertThatCode(() -> EstadoOrden.EN_PROCESO.exigirTransicion(EstadoOrden.LISTA,
				Rol.OPERADOR, null, LIBRES))
			.doesNotThrowAnyException();
	}

	@Test
	void pasarAListasExigeQueLaOrdenTengaLineas() {
		GuardasOrden sinLineas = new GuardasOrden(false, false, 0);

		assertThatThrownBy(() -> EstadoOrden.EN_PROCESO.exigirTransicion(EstadoOrden.LISTA,
				Rol.OPERADOR, null, sinLineas))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("no tiene líneas");
		assertThatCode(() -> EstadoOrden.EN_PROCESO.exigirTransicion(EstadoOrden.LISTA,
				Rol.OPERADOR, null, LIBRES))
			.doesNotThrowAnyException();
	}

	@Test
	void elSecadoPendienteBloqueaSoloElPasoALista() {
		// ADR-056: el secado «por pesar en seco» no impide entrar a proceso…
		GuardasOrden conSecadoPendiente = new GuardasOrden(false, true, true, 0);
		assertThatCode(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.EN_PROCESO,
				Rol.OPERADOR, null, conSecadoPendiente))
			.doesNotThrowAnyException();

		// …pero sí impide marcarla como lista hasta capturar los kilos.
		assertThatThrownBy(() -> EstadoOrden.EN_PROCESO.exigirTransicion(EstadoOrden.LISTA,
				Rol.OPERADOR, null, conSecadoPendiente))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("Hay un secado por pesar en seco")
			.hasMessageContaining("capture los kilos");

		// Sin la marca, EN_PROCESO → LISTA vuelve a despejar.
		assertThatCode(() -> EstadoOrden.EN_PROCESO.exigirTransicion(EstadoOrden.LISTA,
				Rol.OPERADOR, null, new GuardasOrden(false, true, false, 0)))
			.doesNotThrowAnyException();
	}

	@Test
	void entregarExigeSaldoCero() {
		// Límite: 0 entrega, 1 centavo pendiente no entrega (Fase 1 siempre
		// tiene saldo porque anticipo = 0 y total > 0).
		assertThatCode(() -> EstadoOrden.LISTA.exigirTransicion(EstadoOrden.ENTREGADA,
				Rol.OPERADOR, null, new GuardasOrden(false, true, 0)))
			.doesNotThrowAnyException();
		assertThatThrownBy(() -> EstadoOrden.LISTA.exigirTransicion(EstadoOrden.ENTREGADA,
				Rol.OPERADOR, null, new GuardasOrden(false, true, 1)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("saldo 0");
		assertThatThrownBy(() -> EstadoOrden.LISTA.exigirTransicion(EstadoOrden.ENTREGADA,
				Rol.ADMINISTRADOR, null, new GuardasOrden(false, true, 31900)))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("saldo 0");
	}

	@Test
	void cancelarExigeMotivo() {
		assertThatThrownBy(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.CANCELADA,
				Rol.ADMINISTRADOR, null, LIBRES))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("requiere un motivo");
		assertThatThrownBy(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.CANCELADA,
				Rol.ADMINISTRADOR, "", LIBRES))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("requiere un motivo");
		assertThatThrownBy(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.CANCELADA,
				Rol.ADMINISTRADOR, "   ", LIBRES))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("requiere un motivo");
		assertThatCode(() -> EstadoOrden.RECIBIDA.exigirTransicion(EstadoOrden.CANCELADA,
				Rol.ADMINISTRADOR, "El cliente no recogió", LIBRES))
			.doesNotThrowAnyException();
	}

	// --------------------------------------------------------------- estados

	@Test
	void losEstadosTerminalesSeReconocen() {
		assertThat(EstadoOrden.ENTREGADA.esTerminal()).isTrue();
		assertThat(EstadoOrden.CANCELADA.esTerminal()).isTrue();
		assertThat(EstadoOrden.RECIBIDA.esTerminal()).isFalse();
		assertThat(EstadoOrden.EN_PROCESO.esTerminal()).isFalse();
		assertThat(EstadoOrden.LISTA.esTerminal()).isFalse();
	}

	@Test
	void lasEtiquetasDeEstadoEstanEnEspanol() {
		assertThat(EstadoOrden.RECIBIDA.etiqueta()).isEqualTo("Recibida");
		assertThat(EstadoOrden.EN_PROCESO.etiqueta()).isEqualTo("En proceso");
		assertThat(EstadoOrden.LISTA.etiqueta()).isEqualTo("Lista");
		assertThat(EstadoOrden.ENTREGADA.etiqueta()).isEqualTo("Entregada");
		assertThat(EstadoOrden.CANCELADA.etiqueta()).isEqualTo("Cancelada");
	}

}
