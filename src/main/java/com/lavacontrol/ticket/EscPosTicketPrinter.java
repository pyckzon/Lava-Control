package com.lavacontrol.ticket;

import com.github.anastaciocintra.escpos.EscPos;
import com.github.anastaciocintra.escpos.EscPosConst;
import com.github.anastaciocintra.escpos.Style;
import com.github.anastaciocintra.escpos.barcode.BarCode;
import com.github.anastaciocintra.output.PrinterOutputStream;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;

/**
 * Adaptador ESC/POS (spec §11.3 y ADR-032): {@code escpos-coffee} sobre
 * {@code javax.print}, con la tabla {@code CP858_Euro} (tabla 19) elegida
 * <strong>después</strong> de {@code initializePrinter()} porque {@code ESC @}
 * puede reiniciar la tabla por omisión (§14.1), corte de papel al final,
 * folio a doble ancho con su código de barras Code128 en las tres copias.
 *
 * <p>Si la impresora configurada no existe, {@code javax.print} lanza
 * {@code IllegalArgumentException} y el trabajo queda
 * {@link TicketPrintException}: nunca se marca impreso sin papel.</p>
 */
public class EscPosTicketPrinter implements TicketPrinter {

	/**
	 * Abre el flujo de bytes hacia la impresora. Las pruebas inyectan una
	 * salida en memoria para generar los bytes sin hardware (§16.4).
	 */
	@FunctionalInterface
	public interface SalidaImpresora {

		OutputStream abrir(String impresora) throws IOException;

	}

	private final LavaPrintProperties propiedades;
	private final TicketRenderer renderizador;
	private final SalidaImpresora salidas;

	public EscPosTicketPrinter(LavaPrintProperties propiedades, TicketRenderer renderizador) {
		this(propiedades, renderizador,
				nombre -> new PrinterOutputStream(PrinterOutputStream.getPrintServiceByName(nombre)));
	}

	private EscPosTicketPrinter(LavaPrintProperties propiedades, TicketRenderer renderizador,
			SalidaImpresora salidas) {
		this.propiedades = Objects.requireNonNull(propiedades,
				"la configuración no puede ser nula");
		this.renderizador = Objects.requireNonNull(renderizador,
				"el renderizador no puede ser nulo");
		this.salidas = Objects.requireNonNull(salidas, "la salida no puede ser nula");
	}

	/** Misma impresora con un flujo en memoria: para pruebas sin hardware. */
	public static EscPosTicketPrinter conSalida(LavaPrintProperties propiedades,
			TicketRenderer renderizador, SalidaImpresora salidas) {
		return new EscPosTicketPrinter(propiedades, renderizador, salidas);
	}

	@Override
	public void print(TicketDoc doc, TicketCopy copy) throws TicketPrintException {
		String impresora = propiedades.printerName();
		if (impresora.isEmpty()) {
			throw new TicketPrintException(
					"No hay impresora ESC/POS configurada: defina LAVA_PRINTER_NAME.");
		}
		try (EscPos escpos = new EscPos(salidas.abrir(impresora))) {
			// Primero el reinicio; la tabla 19 después, porque ESC @ puede
			// volver a la tabla por omisión (spec §14.1).
			escpos.initializePrinter();
			escpos.setCharacterCodeTable(EscPos.CharacterCodeTable.CP858_Euro);
			// M-3: con 64 columnas el ticket usa Font B (ESC M 1), la fuente
			// angosta de 80 mm; se elige tras ESC @ y antes del primer texto.
			boolean fontB = renderizador.columnas() >= 64;
			if (fontB) {
				escpos.getStyle().setFontName(Style.FontName.Font_B);
			}
			Style doble = new Style().setFontSize(Style.FontSize._2, Style.FontSize._2)
				.setBold(true)
				.setJustification(EscPosConst.Justification.Center);
			if (fontB) {
				doble.setFontName(Style.FontName.Font_B);
			}
			BarCode codigo = new BarCode()
				.setSystem(BarCode.BarCodeSystem.CODE128)
				.setBarCodeSize(2, 90)
				.setHRIPosition(BarCode.BarCodeHRIPosition.BelowBarCode)
				.setJustification(EscPosConst.Justification.Center);
			for (TicketRenderer.Linea linea : renderizador.lineas(doc, copy)) {
				if (linea.destacada()) {
					escpos.writeLF(doble, linea.texto());
					// Código de barras Code128 del folio (GS k), con el folio
					// legible debajo por la posición HRI.
					String contenido = linea.texto().startsWith("Folio: ")
							? linea.texto().substring("Folio: ".length()) : linea.texto();
					// CODE128 de escpos-coffee exige el prefijo de subconjunto {B.
					escpos.write(codigo, "{B" + contenido);
				}
				else {
					escpos.writeLF(linea.texto());
				}
			}
			escpos.feed(3).cut(EscPos.CutMode.FULL);
		}
		catch (IOException | IllegalArgumentException ex) {
			throw new TicketPrintException("No se pudo imprimir en \"" + impresora + "\".", ex);
		}
	}

}
