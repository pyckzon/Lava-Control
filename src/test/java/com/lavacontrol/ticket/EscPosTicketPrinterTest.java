package com.lavacontrol.ticket;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Adaptador ESC/POS (spec §11.3, §14.1 y §16.4): genera los bytes con un
 * flujo en memoria —sin impresora física— y verifica el reinicio, la tabla
 * CP858 (tabla 19) elegida después de inicializar, el corte de papel y el
 * folio a doble ancho. Una impresora que no existe falla con
 * {@link TicketPrintException}.
 */
class EscPosTicketPrinterTest {

	private static final Charset CP858 = Charset.forName("CP858");

	private LavaPrintProperties propiedades;
	private TicketRenderer renderizador;

	@BeforeEach
	void preparar() {
		propiedades = new LavaPrintProperties("escpos", "./tickets", 80, 48,
				"Impresora de Prueba");
		renderizador = new TicketRenderer(48);
	}

	@Test
	void imprimeIniciaConLaTablaCp858DespuesDelReinicioYCortaElPapel() throws Exception {
		ByteArrayOutputStream flujo = new ByteArrayOutputStream();
		EscPosTicketPrinter impresora = EscPosTicketPrinter.conSalida(propiedades, renderizador,
				nombre -> flujo);

		impresora.print(documentoEjemplo(), TicketCopy.CLIENTE);

		byte[] bytes = flujo.toByteArray();
		// ESC @ primero (reinicio)...
		assertThat(buscar(bytes, (byte) 0x1B, (byte) 0x40)).isZero();
		// ...y la tabla 19 (CP858) DESPUÉS, como manda §14.1.
		int tabla = buscar(bytes, (byte) 0x1B, (byte) 0x74, (byte) 19);
		assertThat(tabla).isGreaterThan(0);
		// Corte de papel: GS V FULL al final.
		assertThat(buscar(bytes, (byte) 0x1D, (byte) 0x56, (byte) 0x30)).isGreaterThan(tabla);

		// El texto sale codificado en CP858: ñ, acentos y folio enteros.
		String texto = new String(bytes, CP858);
		assertThat(texto).contains("María Fernández").contains("LAV-2026-000001")
			.contains("IVA incluido 16%: $19.84");
	}

	@Test
	void laCanastaEscribeElFolioConDobleAnchoYDobleAlto() throws Exception {
		ByteArrayOutputStream flujo = new ByteArrayOutputStream();
		EscPosTicketPrinter impresora = EscPosTicketPrinter.conSalida(propiedades, renderizador,
				nombre -> flujo);

		impresora.print(documentoEjemplo(), TicketCopy.CANASTA);

		byte[] bytes = flujo.toByteArray();
		// GS ! n con n = 0x11: ancho y alto dobles (FontSize._2).
		int doble = buscar(bytes, (byte) 0x1D, (byte) 0x21, (byte) 0x11);
		assertThat(doble).isNotNegative();
		// El folio de CANASTA va a doble ancho y centrado (ESC a 1).
		assertThat(new String(bytes, CP858)).contains("LAV-2026-000001");
		// Y sin ningún importe.
		assertThat(new String(bytes, CP858)).doesNotContain("$");
	}

	@Test
	void elFolioVaADobleTamanoEnLasTresCopiasAntesDelTextoDelFolio() throws Exception {
		for (TicketCopy copia : TicketCopy.values()) {
			ByteArrayOutputStream flujo = new ByteArrayOutputStream();
			EscPosTicketPrinter impresora = EscPosTicketPrinter.conSalida(propiedades,
					renderizador, nombre -> flujo);
			impresora.print(documentoEjemplo(), copia);

			byte[] bytes = flujo.toByteArray();
			int doble = buscar(bytes, (byte) 0x1D, (byte) 0x21, (byte) 0x11);
			int folio = buscar(bytes, "LAV-2026-000001".getBytes(CP858));
			assertThat(doble).as("%s: comando de doble tamaño", copia).isNotNegative();
			assertThat(folio).as("%s: folio presente", copia).isNotNegative();
			assertThat(doble).as("%s: el tamaño va antes del folio", copia)
				.isLessThan(folio);
			// M1: GS k (0x1D 0x6B) del barcode, tras el folio en texto, con
			// el contenido Code128 ({B + folio) presente en el flujo.
			int gsk = buscar(bytes, (byte) 0x1D, (byte) 0x6B);
			assertThat(gsk).as("%s: comando GS k de barcode", copia).isGreaterThan(folio);
			int contenido = buscar(bytes, "{BLAV-2026-000001".getBytes(CP858));
			assertThat(contenido).as("%s: contenido del barcode tras GS k", copia)
				.isGreaterThan(gsk);
		}
	}

	@Test
	void siLaImpresoraNoExisteFallaConTicketPrintException() {
		EscPosTicketPrinter impresora = EscPosTicketPrinter.conSalida(propiedades, renderizador,
				nombre -> {
					// Así falla PrinterOutputStream.getPrintServiceByName.
					throw new IllegalArgumentException("printServiceName is not found");
				});

		assertThatThrownBy(() -> impresora.print(documentoEjemplo(), TicketCopy.CLIENTE))
			.isInstanceOf(TicketPrintException.class)
			.hasMessageContaining("Impresora de Prueba");
	}

	@Test
	void sinImpresoraConfiguradaFallaAntesDeEscribirNada() {
		LavaPrintProperties sinNombre = new LavaPrintProperties("escpos", "./tickets", 80, 48, "");
		EscPosTicketPrinter impresora = EscPosTicketPrinter.conSalida(sinNombre, renderizador,
				nombre -> new ByteArrayOutputStream());

		assertThatThrownBy(() -> impresora.print(documentoEjemplo(), TicketCopy.CLIENTE))
			.isInstanceOf(TicketPrintException.class)
			.hasMessageContaining("LAVA_PRINTER_NAME");
	}

	@Test
	void con64ColumnasUsaFontBTrasLaTablaCp858() throws Exception {
		// A48 (Font A): no aparece la selección de Font B (ESC M 1).
		ByteArrayOutputStream flujo48 = new ByteArrayOutputStream();
		EscPosTicketPrinter.conSalida(propiedades, renderizador, nombre -> flujo48)
			.print(documentoEjemplo(), TicketCopy.CLIENTE);
		assertThat(buscar(flujo48.toByteArray(), (byte) 0x1B, (byte) 0x4D, (byte) 0x31))
			.isNegative();

		// M-3: a64 columnas se elige Font B (ESC M 1) después de ESC @ y de
		// la tabla19, antes del primer texto.
		ByteArrayOutputStream flujo64 = new ByteArrayOutputStream();
		LavaPrintProperties propiedades64 = new LavaPrintProperties("escpos", "./tickets", 80, 64,
				"Impresora de Prueba");
		EscPosTicketPrinter.conSalida(propiedades64, new TicketRenderer(64),
				nombre -> flujo64)
			.print(documentoEjemplo(), TicketCopy.CLIENTE);

		byte[] bytes = flujo64.toByteArray();
		int reinicio = buscar(bytes, (byte) 0x1B, (byte) 0x40);
		int tabla = buscar(bytes, (byte) 0x1B, (byte) 0x74, (byte) 19);
		int fontB = buscar(bytes, (byte) 0x1B, (byte) 0x4D, (byte) 0x31);
		assertThat(reinicio).isZero();
		assertThat(tabla).isGreaterThan(reinicio);
		assertThat(fontB).isGreaterThan(tabla);
		// Y el texto sigue llegando completo en CP858.
		assertThat(new String(bytes, CP858)).contains("María Fernández");
	}

	// --------------------------------------------------------------- apoyo

	/** La posición de la primera secuencia, o -1 si no está. */
	private static int buscar(byte[] bytes, byte... secuencia) {
		externo: for (int i = 0; i <= bytes.length - secuencia.length; i++) {
			for (int j = 0; j < secuencia.length; j++) {
				if (bytes[i + j] != secuencia[j]) {
					continue externo;
				}
			}
			return i;
		}
		return -1;
	}

	private static TicketDoc documentoEjemplo() {
		return new TicketDoc("LAV-2026-000001", "13/12/2026", "10:30", "15/12/2026",
				new TicketDoc.Negocio("Lava Limpia Sintética", "Calle Ejemplo #000",
						"0000000000", "Nosotros lo hacemos por ti"),
				"María Fernández", "5551234567", "Calle Sintética #10", "Ana López", "Recibida",
				List.of(new TicketDoc.Linea("Lavado 6.2 kg", "6.2 kg", "$124.00")),
				"$124.00", "$19.84", 8100L, "Recoger antes del viernes",
				new TicketDoc.Planchado(3, 1, 0), null, 0);
	}

}
