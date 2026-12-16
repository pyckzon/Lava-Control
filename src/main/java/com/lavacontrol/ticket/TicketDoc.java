package com.lavacontrol.ticket;

import java.util.List;
import java.util.Objects;

/**
 * Documento de ticket inmutable y ya resuelto (spec §11.3 y §11.1, ADR-055):
 * solo datos calculados y formateados por {@code order} —textos, importes
 * como texto, fechas ya convertidas a la zona del negocio y el cargo de
 * domicilio en centavos—. Aquí no hay cálculo de dinero ni acceso a la base:
 * el módulo {@code ticket} imprime lo que recibe.
 *
 * <p>Una sola instancia sirve para las tres copias: quién imprime qué es
 * decisión del renderizador según {@link TicketCopy} (CLIENTE con los datos
 * de contacto del negocio y sin dirección ni teléfono del cliente, CONTROL
 * con los datos completos del cliente y CANASTA sin encabezado del negocio
 * —folio, nombre y servicios sin precios—; ADR-055).</p>
 *
 * @param folio          formato {@code LAV-AAAA-000001}; doble ancho en las tres copias
 * @param fecha          fecha de creación ya formateada ({@code dd/MM/yyyy})
 * @param hora           hora de creación ya formateada ({@code HH:mm})
 * @param fechaEntrega   fecha de entrega estimada; puede ser {@code null}
 * @param negocio        snapshot de la identidad del negocio (ADR-045)
 * @param clienteNombre  nombre del cliente
 * @param clienteTelefono teléfono del cliente; puede ser {@code null} o vacío
 * @param clienteDireccion domicilio del cliente; puede ser {@code null} o vacío
 * @param operador       nombre de quien creó la orden; va en {@code CONTROL}
 * @param estado         estado de la orden en español (etiqueta de §9)
 * @param lineas         servicios con descripción, cantidad e importe
 * @param total          total ya formateado, por ejemplo {@code $124.00}
 * @param iva            IVA ya formateado; informativo (§11.2)
 * @param domicilioCentavos cargo de entrega en centavos; 0 si el cliente
 *                         recoge en el local (ADR-055)
 * @param notas          notas internas; van en {@code CONTROL}
 * @param planchado      piezas de planchado normal/grande/especial; en {@code CONTROL}
 * @param reimpresion    etiqueta {@code REIMPRESIÓN N.º X} o {@code null} en originales
 * @param numeroReimpresion número de reimpresión (0 en originales); con él el
 *                          PDF se llama {@code …-CLIENTE-R2.pdf} y no
 *                          sobrescribe al original (revisión LOW-7)
 * @param anticipoCentavos anticipos ya pagados de la orden (Fase 2); 0 = sin pago
 * @param saldoCentavos    saldo pendiente tras el anticipo (nunca negativo)
 * @param ahorroPromocionCentavos ahorro de la promoción de miércoles ya
 *                          aplicado en el total; 0 si no aplicó
 */
public record TicketDoc(
		String folio,
		String fecha,
		String hora,
		String fechaEntrega,
		Negocio negocio,
		String clienteNombre,
		String clienteTelefono,
		String clienteDireccion,
		String operador,
		String estado,
		List<Linea> lineas,
		String total,
		String iva,
		long domicilioCentavos,
		String notas,
		Planchado planchado,
		String reimpresion,
		int numeroReimpresion,
		long anticipoCentavos,
		long saldoCentavos,
		long ahorroPromocionCentavos) {

	/** Documento sin pago registrado (compatibilidad con construcciones previas). */
	public TicketDoc(String folio, String fecha, String hora, String fechaEntrega,
			Negocio negocio, String clienteNombre, String clienteTelefono,
			String clienteDireccion, String operador, String estado,
			java.util.List<Linea> lineas, String total, String iva,
			long domicilioCentavos, String notas, Planchado planchado,
			String reimpresion, int numeroReimpresion) {
		this(folio, fecha, hora, fechaEntrega, negocio, clienteNombre, clienteTelefono,
				clienteDireccion, operador, estado, lineas, total, iva, domicilioCentavos,
				notas, planchado, reimpresion, numeroReimpresion, 0L, 0L, 0L);
	}

	public TicketDoc {
		Objects.requireNonNull(folio, "el folio no puede ser nulo");
		Objects.requireNonNull(fecha, "la fecha no puede ser nula");
		Objects.requireNonNull(negocio, "el negocio no puede ser nulo");
		Objects.requireNonNull(estado, "el estado no puede ser nulo");
		Objects.requireNonNull(lineas, "las líneas no pueden ser nulas");
		Objects.requireNonNull(total, "el total no puede ser nulo");
		Objects.requireNonNull(iva, "el IVA no puede ser nulo");
		if (domicilioCentavos < 0) {
			throw new IllegalArgumentException(
					"El cargo de domicilio no puede ser negativo: " + domicilioCentavos);
		}
		if (numeroReimpresion < 0) {
			throw new IllegalArgumentException(
					"El número de reimpresión no puede ser negativo: " + numeroReimpresion);
		}
		if (anticipoCentavos < 0 || saldoCentavos < 0 || ahorroPromocionCentavos < 0) {
			throw new IllegalArgumentException(
					"Anticipo, saldo y ahorro de promoción no pueden ser negativos.");
		}
		lineas = List.copyOf(lineas);
	}

	/** La misma copia marcada como reimpresión N.º {@code numero} (plan §5.8). */
	public TicketDoc conReimpresion(String etiqueta, int numero) {
		return new TicketDoc(folio, fecha, hora, fechaEntrega, negocio, clienteNombre,
				clienteTelefono, clienteDireccion, operador, estado, lineas, total, iva,
				domicilioCentavos, notas, planchado, etiqueta, numero, anticipoCentavos,
				saldoCentavos, ahorroPromocionCentavos);
	}

	/** Identidad del negocio capturada en {@code /setup} (ADR-045). */
	public record Negocio(String nombre, String direccion, String telefono, String lema) {

		public Negocio {
			Objects.requireNonNull(nombre, "el nombre del negocio no puede ser nulo");
		}

	}

	/**
	 * Línea de servicio ya formateada. {@code cantidad} es {@code null} cuando
	 * la línea no lleva columna de cantidad (spec §11.2); {@code subtotal} es
	 * el importe como texto y la copia {@code CANASTA} no lo imprime.
	 */
	public record Linea(String descripcion, String cantidad, String subtotal) {

		public Linea {
			Objects.requireNonNull(descripcion, "la descripción no puede ser nula");
			Objects.requireNonNull(subtotal, "el subtotal no puede ser nulo");
		}

		/** ¿La línea lleva columna de cantidad a la derecha? */
		public boolean conCantidad() {
			return cantidad != null && !cantidad.isBlank();
		}

	}

	/** Piezas de planchado por categoría para el control de comisión (§5.8). */
	public record Planchado(int normal, int grande, int especial) {

		/** ¿Hay algo que mostrar? Todas las categorías en cero se omiten. */
		public boolean hay() {
			return normal > 0 || grande > 0 || especial > 0;
		}

	}

}
