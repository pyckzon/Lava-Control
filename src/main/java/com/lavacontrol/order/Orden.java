package com.lavacontrol.order;

import com.lavacontrol.shared.Dinero;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Orden con sus ítems (spec §4): importes exactos en centavos, estado de la
 * máquina de §9 y snapshot de lo que se cobró. En Fase 1 el ahorro y el
 * domicilio valen 0, el anticipo 0 y el saldo es igual al total (spec §1).
 */
public record Orden(
		long id,
		String folio,
		long clienteId,
		EstadoOrden estado,
		Instant creadoAt,
		Instant actualizadoAt,
		LocalDate fechaEntregaEstimada,
		Dinero subtotal,
		Long promocionId,
		Dinero ahorro,
		Dinero domicilio,
		Long domicilioMetros,
		String domicilioDetalle,
		Dinero iva,
		Dinero total,
		Dinero anticipo,
		Dinero saldo,
		long creadoPor,
		int version,
		String notas,
		Instant completadoAt,
		Dinero almacenamiento,
		int almacenamientoDias,
		boolean almacenamientoCancelado,
		List<OrdenItem> items) {

	public Orden {
		Objects.requireNonNull(folio, "el folio no puede ser nulo");
		Objects.requireNonNull(estado, "el estado no puede ser nulo");
		Objects.requireNonNull(creadoAt, "creado_at no puede ser nulo");
		Objects.requireNonNull(actualizadoAt, "actualizado_at no puede ser nulo");
		Objects.requireNonNull(subtotal, "el subtotal no puede ser nulo");
		Objects.requireNonNull(iva, "el IVA no puede ser nulo");
		Objects.requireNonNull(total, "el total no puede ser nulo");
		Objects.requireNonNull(saldo, "el saldo no puede ser nulo");
		Objects.requireNonNull(items, "los ítems no pueden ser nulos");
		Objects.requireNonNull(almacenamiento, "el almacenamiento no puede ser nulo");
		if (domicilioMetros != null && domicilioMetros <= 0) {
			throw new IllegalArgumentException(
					"Los metros de domicilio deben ser mayores que cero: " + domicilioMetros);
		}
		items = List.copyOf(items);
	}

	/** La misma orden con sus ítems, como la devuelve la lectura por folio. */
	public Orden conItems(List<OrdenItem> items) {
		return new Orden(id, folio, clienteId, estado, creadoAt, actualizadoAt,
				fechaEntregaEstimada, subtotal, promocionId, ahorro, domicilio, domicilioMetros,
				domicilioDetalle, iva, total, anticipo,
				saldo, creadoPor, version, notas, completadoAt, almacenamiento,
				almacenamientoDias, almacenamientoCancelado, items);
	}

}
