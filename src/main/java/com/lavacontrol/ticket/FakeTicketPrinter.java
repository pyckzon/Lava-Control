package com.lavacontrol.ticket;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Adaptador falso (spec §11.3): captura los documentos en memoria para las
 * pruebas —sin impresora física, sin archivos y sin red—. Solo se selecciona
 * con {@code lava.print.mode: fake}, que es la configuración de los tests
 * (§16.4); en producción el default sigue siendo {@code pdf}.
 */
public class FakeTicketPrinter implements TicketPrinter {

	private final TicketRenderer renderizador;
	private final List<Captura> capturas = new CopyOnWriteArrayList<>();
	private final Set<TicketCopy> fallas = ConcurrentHashMap.newKeySet();

	public FakeTicketPrinter(TicketRenderer renderizador) {
		this.renderizador = renderizador;
	}

	@Override
	public void print(TicketDoc doc, TicketCopy copy) throws TicketPrintException {
		if (fallas.contains(copy)) {
			throw new TicketPrintException(
					"Impresión falsa falla a propósito (" + copy.name() + ").");
		}
		capturas.add(new Captura(doc, copy, renderizador.texto(doc, copy)));
	}

	/** Todo lo que la impresora falsa recibió, en orden. */
	public List<Captura> capturas() {
		return List.copyOf(capturas);
	}

	/** Fuerza el fallo de una copia: la cola debe dejarla {@code FALLIDO}. */
	public void fallarEn(TicketCopy... copias) {
		fallas.addAll(List.of(copias));
	}

	/** Fuerza el fallo de las tres copias. */
	public void fallarTodo() {
		fallas.addAll(List.of(TicketCopy.values()));
	}

	/** Limpia capturas y fallas (las pruebas lo llaman en cada preparación). */
	public void limpiar() {
		capturas.clear();
		fallas.clear();
	}

	/** Lo que recibió la impresora falsa: el documento, la copia y su texto. */
	public record Captura(TicketDoc doc, TicketCopy copy, String texto) {
	}

}
