package com.lavacontrol.order;

import com.lavacontrol.identity.Rol;
import com.lavacontrol.shared.AccesoDenegadoException;
import com.lavacontrol.shared.ReglaNegocioException;

import java.util.Objects;

/**
 * Estados de la orden y máquina de transiciones (spec §9).
 *
 * <pre>
 * RECIBIDA ──> EN_PROCESO ──> LISTA ──> ENTREGADA
 *     │             │            │
 *     └─────────────┴────────────┴──> CANCELADA
 *                   LISTA ──(reproceso, admin)──> EN_PROCESO
 * </pre>
 *
 * La máquina es pura: no toca la base ni el reloj. {@link OrdenService} es
 * quien carga las guardas de la orden y se las pasa dentro de su transacción;
 * el filtro web futuro volverá a validar el rol (defensa en profundidad,
 * ADR-041). {@code ENTREGADA} y {@code CANCELADA} son terminales: cancelar no
 * borra la orden ni sus líneas, solo cambia el estado.
 */
public enum EstadoOrden {

	RECIBIDA, EN_PROCESO, LISTA, ENTREGADA, CANCELADA;

	/** ¿Un estado del que ya no se sale nunca? */
	public boolean esTerminal() {
		return this == ENTREGADA || this == CANCELADA;
	}

	/** Nombre para mostrar en pantallas, en español (spec §14). */
	public String etiqueta() {
		return switch (this) {
			case RECIBIDA -> "Recibida";
			case EN_PROCESO -> "En proceso";
			case LISTA -> "Lista";
			case ENTREGADA -> "Entregada";
			case CANCELADA -> "Cancelada";
		};
	}

	/**
	 * Exige que la transición sea legal (spec §9): primero la tabla de
	 * transiciones, luego el rol y al final las guardas.
	 *
	 * @param destino estado al que se quiere pasar
	 * @param rol     rol del actor que ejecuta la transición
	 * @param motivo  motivo de cancelación; obligatorio solo en {@code CANCELADA}
	 * @param guardas estado real de la orden para las guardas de la transición
	 * @throws ReglaNegocioException   si la transición o una guarda no se cumplen
	 * @throws AccesoDenegadoException si el rol no está autorizado (la capa web
	 *                                 lo mapeará a HTTP 403)
	 */
	public void exigirTransicion(EstadoOrden destino, Rol rol, String motivo,
			GuardasOrden guardas) {
		Objects.requireNonNull(destino, "el estado destino no puede ser nulo");
		Objects.requireNonNull(rol, "el rol no puede ser nulo");
		Objects.requireNonNull(guardas, "las guardas no pueden ser nulas");

		if (!transicionEnTabla(destino)) {
			throw new ReglaNegocioException(esTerminal()
					? "La orden está en estado " + name()
							+ ": es terminal y no admite más transiciones."
					: "La orden no puede pasar de " + name() + " a " + destino.name() + ".");
		}
		exigirRol(destino, rol);
		exigirGuardas(destino, motivo, guardas);
	}

	/** La tabla de §9; los estados terminales no tienen salidas. */
	private boolean transicionEnTabla(EstadoOrden destino) {
		return switch (this) {
			case RECIBIDA -> destino == EN_PROCESO || destino == CANCELADA;
			case EN_PROCESO -> destino == LISTA || destino == CANCELADA;
			case LISTA -> destino == ENTREGADA || destino == EN_PROCESO
					|| destino == CANCELADA;
			case ENTREGADA, CANCELADA -> false;
		};
	}

	/** Cancelación y reproceso son solo del administrador (§9). */
	private void exigirRol(EstadoOrden destino, Rol rol) {
		if (requiereAdministrador(destino)) {
			if (rol != Rol.ADMINISTRADOR) {
				throw new AccesoDenegadoException(destino == CANCELADA
						? "Solo el administrador puede cancelar una orden."
						: "Solo el administrador puede reabrir una orden para reproceso.");
			}
		}
		else if (rol != Rol.OPERADOR && rol != Rol.ADMINISTRADOR) {
			throw new AccesoDenegadoException(
					"Solo el operador y el administrador pueden cambiar el estado de una orden.");
		}
	}

	/** Cancelación y reproceso desde LISTA son solo del administrador (§9). */
	private boolean requiereAdministrador(EstadoOrden destino) {
		return destino == CANCELADA || (this == LISTA && destino == EN_PROCESO);
	}

	/** Guardas de §9 y §10, con el motivo obligatorio de la cancelación. */
	private void exigirGuardas(EstadoOrden destino, String motivo, GuardasOrden guardas) {
		if (this == RECIBIDA && destino == EN_PROCESO) {
			// §10: una orden con costura sin autorizar no avanza.
			exigirSinPendientes(guardas, destino);
		}
		if (this == EN_PROCESO && destino == LISTA) {
			// §10.5: una orden con costura pendiente nunca se marca LISTA.
			exigirSinPendientes(guardas, destino);
			if (!guardas.tieneItems()) {
				throw new ReglaNegocioException(
						"La orden no tiene líneas: no puede pasar a LISTA.");
			}
			// ADR-056: el secado por pesar en seco espera la báscula antes
			// de dar la orden por terminada.
			if (guardas.secadoPendiente()) {
				throw new ReglaNegocioException(
						"Hay un secado por pesar en seco: capture los kilos antes de "
								+ "marcar la orden como lista.");
			}
		}
		if (this == LISTA && destino == ENTREGADA && guardas.saldoCentavos() != 0) {
			throw new ReglaNegocioException(
					"La orden solo se entrega con saldo 0: todavía tiene saldo pendiente.");
		}
		if (destino == CANCELADA && (motivo == null || motivo.isBlank())) {
			throw new ReglaNegocioException("La cancelación requiere un motivo.");
		}
	}

	/** §10: ninguna transición avanza con líneas pendientes de autorización. */
	private static void exigirSinPendientes(GuardasOrden guardas, EstadoOrden destino) {
		if (guardas.pendientesAutorizacion()) {
			throw new ReglaNegocioException(
					"La orden tiene líneas pendientes de autorización: no puede pasar a "
							+ destino.name() + ".");
		}
	}

}
