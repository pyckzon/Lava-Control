package com.lavacontrol.ticket;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Renderizador de texto puro (spec §11.1, §11.2, §16.4 y ADR-055): goldens
 * por copia —CLIENTE con los datos de contacto del negocio y sin dirección
 * ni teléfono del cliente, CONTROL con los datos completos del cliente,
 * CANASTA sin encabezado del negocio y solo folio, nombre y servicios sin
 * precios—, retícula de48 columnas con importes a la derecha,
 * truncado con {@code ...} ASCII, etiquetas «Carga N», aviso de mínimo,
 * banner de tramos y el saneado a CP858. Sin I/O: todo se compara contra
 * texto esperado escrito a mano.
 */
class TicketRendererTest {

	private static final int COLUMNAS = 48;

	private final TicketRenderer renderizador = new TicketRenderer(COLUMNAS);

	// ------------------------------------------------------------- golden

	@Test
	void laCopiaClienteTraeElContactoDelNegocioYElDomicilioConCosto() {
		String esperado = String.join("\n",
				" ".repeat(13) + "Lava Limpia Sintética",
				" ".repeat(15) + "Calle Ejemplo #000",
				" ".repeat(16) + "Tel. 0000000000",
				" ".repeat(10) + "\"Nosotros lo hacemos por ti\"",
				"-".repeat(COLUMNAS),
				"Folio: LAV-2026-000001",
				"Fecha: 13/12/2026",
				"Entrega: 15/12/2026",
				"Cliente: María Fernández",
				"-".repeat(COLUMNAS),
				"Lavado 6.2 kg" + " ".repeat(17) + "  6.2 kg" + " " + "  $124.00",
				"Servicio a domicilio" + " ".repeat(18) + " " + "   $81.00",
				"-".repeat(COLUMNAS),
				"Total" + " ".repeat(34) + "  $124.00",
				"IVA incluido 16%: $19.84",
				"AVISO IMPORTANTE - RECOLECCIÓN DE PRENDAS",
				"Una vez notificado que su servicio está",
				"terminado y disponible para entrega, cuenta con",
				"un plazo de 15 días naturales para recoger sus",
				"prendas, contados a partir de la fecha de",
				"entrega pactada. Transcurrido dicho plazo, se",
				"aplicará un cargo por almacenamiento de $2.00",
				"por día natural, hasta que las prendas sean",
				"recogidas. Al solicitar nuestro servicio, usted",
				"reconoce haber sido informado de estas",
				"condiciones y acepta los cargos",
				"correspondientes.");

		String texto = renderizador.texto(documentoEjemplo(), TicketCopy.CLIENTE);

		assertThat(texto).isEqualTo(esperado);
		// Con el contacto del negocio; sin dirección ni teléfono del cliente.
		assertThat(texto).contains("Calle Ejemplo #000", "Tel. 0000000000")
			.doesNotContain("Calle Sintética #10")
			.doesNotContain("5551234567");
		// El folio va a doble ancho en las tres copias.
		List<TicketRenderer.Linea> lineas = renderizador.lineas(documentoEjemplo(),
				TicketCopy.CLIENTE);
		assertThat(lineas.get(5).destacada()).isTrue();
		assertThat(lineas.get(5).texto()).isEqualTo("Folio: LAV-2026-000001");
	}

	@Test
	void laCopiaControlTraeDatosCompletosOperadorEstadoYPlanchado() {
		List<TicketRenderer.Linea> lineas = renderizador.lineas(documentoEjemplo(),
				TicketCopy.CONTROL);
		List<String> textos = textosDe(lineas);

		// Negocio solo con nombre y lema; cliente completo (Nombre /
		// Domicilio / Teléfono). Sin dirección ni teléfono del negocio.
		assertThat(String.join("\n", textos)).doesNotContain("Calle Ejemplo #000")
			.doesNotContain("Tel. 0000000000");
		assertThat(textos).contains("Domicilio: Calle Sintética #10", "Tel: 5551234567",
				"Cliente: María Fernández", "Hora: 10:30",
				"Operador: Ana López", "Estado: Recibida",
				"Planchado: normal 3, grande 1, especial 0");
		// Folio resaltado (tras el encabezado mínimo) y renglón de domicilio.
		assertThat(lineas.get(3).destacada()).isTrue();
		assertThat(lineas.get(3).texto()).isEqualTo("Folio: LAV-2026-000001");
		assertThat(String.join("\n", textos)).contains("Servicio a domicilio");
		// Sin leyenda de recoger: es copia interna.
		assertThat(textos).doesNotContain("15 días después de la fecha de entrega no nos");
	}

	@Test
	void laCopiaCanastaSoloTieneNombreServiciosYSinPrecios() {
		List<TicketRenderer.Linea> lineas = renderizador.lineas(documentoEjemplo(),
				TicketCopy.CANASTA);
		List<String> textos = textosDe(lineas);
		String texto = String.join("\n", textos);

		// Ni importes, ni total, ni IVA, ni costo de domicilio (ADR-055).
		assertThat(texto).doesNotContain("$");
		assertThat(texto).doesNotContain("Total").doesNotContain("IVA");
		// Sin observaciones, sin fecha estimada ni casilla de entrega.
		assertThat(texto).doesNotContain("Fecha estimada").doesNotContain("[ ] Entregado");
		// Sin encabezado del negocio: el folio es el primer elemento.
		assertThat(textos).contains("Cliente: María Fernández", "Servicio a domicilio");
		assertThat(texto).doesNotContain("Lava Limpia Sintética")
			.doesNotContain("Calle Ejemplo #000");
		assertThat(textos).doesNotContain("Domicilio: Calle Sintética #10")
			.doesNotContain("Tel: 5551234567");
		assertThat(lineas.get(0).destacada()).isTrue();
		assertThat(lineas.get(0).texto()).isEqualTo("Folio: LAV-2026-000001");
		// La línea de servicio conserva la cantidad, sin importe.
		assertThat(textos.get(3)).startsWith("Lavado 6.2 kg").hasSize(COLUMNAS);
	}

	// ------------------------- secado pendiente y solo entrega (ADR-056)

	@Test
	void lasTresCopiasMarcanElSecadoPorPesarYElDomicilioSoloEntrega() {
		TicketDoc doc = documentoPendiente();

		// CLIENTE: golden completo —«Por pesar» en cantidad e importe, el
		// domicilio de solo entrega en $41.00 y el total sin el secado.
		String cliente = renderizador.texto(doc, TicketCopy.CLIENTE);
		assertThat(cliente).isEqualTo(String.join("\n",
				" ".repeat(13) + "Lava Limpia Sintética",
				" ".repeat(15) + "Calle Ejemplo #000",
				" ".repeat(16) + "Tel. 0000000000",
				" ".repeat(10) + "\"Nosotros lo hacemos por ti\"",
				"-".repeat(COLUMNAS),
				"Folio: LAV-2026-000001",
				"Fecha: 13/12/2026",
				"Entrega: 15/12/2026",
				"Cliente: María Fernández",
				"-".repeat(COLUMNAS),
				"Lavado 6.2 kg" + " ".repeat(17) + "  6.2 kg" + " " + "  $124.00",
				"Secado (por pesar en seco)   Por pesar Por pesar",
				"Servicio a domicilio" + " ".repeat(18) + " " + "   $41.00",
				"-".repeat(COLUMNAS),
				"Total" + " ".repeat(34) + "  $165.00",
				"IVA incluido 16%: $22.76",
				"AVISO IMPORTANTE - RECOLECCIÓN DE PRENDAS",
				"Una vez notificado que su servicio está",
				"terminado y disponible para entrega, cuenta con",
				"un plazo de 15 días naturales para recoger sus",
				"prendas, contados a partir de la fecha de",
				"entrega pactada. Transcurrido dicho plazo, se",
				"aplicará un cargo por almacenamiento de $2.00",
				"por día natural, hasta que las prendas sean",
				"recogidas. Al solicitar nuestro servicio, usted",
				"reconoce haber sido informado de estas",
				"condiciones y acepta los cargos",
				"correspondientes."));
		assertThat(cliente).doesNotContain("Calle Sintética #10")
			.doesNotContain("5551234567");

		// CONTROL: mismas líneas con los datos completos del cliente.
		List<String> control = textosDe(renderizador.lineas(doc, TicketCopy.CONTROL));
		assertThat(String.join("\n", control))
			.contains("Secado (por pesar en seco)   Por pesar Por pesar")
			.contains("Servicio a domicilio")
			.contains("$41.00")
			.contains("Domicilio: Calle Sintética #10", "Tel: 5551234567");

		// CANASTA: la línea y «Por pesar» siguen, sin un solo precio.
		List<String> canasta = textosDe(renderizador.lineas(doc, TicketCopy.CANASTA));
		String canastaTexto = String.join("\n", canasta);
		assertThat(canastaTexto).contains("Secado (por pesar en seco)")
			.contains("Por pesar")
			.contains("Servicio a domicilio");
		assertThat(canastaTexto).doesNotContain("$");
	}

	@Test
	void lasCopiasConPagoMuestranPromoAnticipoSaldoYPagado() {
		TicketDoc base = documentoEjemplo();
		TicketDoc conPago = new TicketDoc(base.folio(), base.fecha(), base.hora(),
				base.fechaEntrega(), base.negocio(), base.clienteNombre(),
				base.clienteTelefono(), base.clienteDireccion(), base.operador(),
				base.estado(), base.lineas(), base.total(), base.iva(),
				base.domicilioCentavos(), base.notas(), base.planchado(),
				base.reimpresion(), base.numeroReimpresion(), 5000L, 7400L, 1240L);

		String cliente = renderizador.texto(conPago, TicketCopy.CLIENTE);
		assertThat(cliente).contains("Promoción miércoles", "-$12.40", "Anticipo: $50.00",
				"Pendiente de Pagar: $74.00").doesNotContain("PAGADO");
		String control = renderizador.texto(conPago, TicketCopy.CONTROL);
		assertThat(control).contains("Promoción miércoles", "Anticipo: $50.00",
				"Pendiente de Pagar: $74.00");
		String canasta = renderizador.texto(conPago, TicketCopy.CANASTA);
		assertThat(canasta).doesNotContain("$").doesNotContain("Promoción")
			.doesNotContain("Anticipo").doesNotContain("PAGADO");

		TicketDoc pagado = new TicketDoc(base.folio(), base.fecha(), base.hora(),
				base.fechaEntrega(), base.negocio(), base.clienteNombre(),
				base.clienteTelefono(), base.clienteDireccion(), base.operador(),
				base.estado(), base.lineas(), base.total(), base.iva(),
				base.domicilioCentavos(), base.notas(), base.planchado(),
				base.reimpresion(), base.numeroReimpresion(), 12400L, 0L, 0L);
		assertThat(renderizador.texto(pagado, TicketCopy.CLIENTE))
			.contains("Anticipo: $124.00", "Saldo: $0.00", "PAGADO");
	}

	// -------------------------------------------------- truncado y alineación

	@Test
	void laDescripcionLargaSeTruncaConPuntosSinDesalinearElImporte() {
		TicketDoc documento = documentoConLinea(
				"Lavado de cobijas y sábanas muy grandes", "6.2 kg", "$124.00");

		String linea = renderizador.lineas(documento, TicketCopy.CLIENTE).get(10).texto();

		// Ancho exacto de la retícula y los tres campos en su columna.
		assertThat(linea).hasSize(COLUMNAS);
		assertThat(linea.substring(0, 29)).endsWith("...").hasSize(29);
		assertThat(linea.substring(30, 38)).isEqualTo("  6.2 kg");
		assertThat(linea.substring(39)).isEqualTo("  $124.00");
	}

	@Test
	void elTotalSeAlineaALaDerechaEnSuColumna() {
		TicketDoc documento = documentoEjemplo();
		TicketDoc caro = new TicketDoc(documento.folio(), documento.fecha(), documento.hora(),
				documento.fechaEntrega(), documento.negocio(), documento.clienteNombre(),
				documento.clienteTelefono(), documento.clienteDireccion(),
				documento.operador(), documento.estado(),
				List.of(new TicketDoc.Linea("Lavado 6.2 kg", "6.2 kg", "$1,234.50")),
				"$1,234.50", documento.iva(), 0L, null, null, null, 0);

		String total = renderizador.lineas(caro, TicketCopy.CLIENTE).get(12).texto();

		assertThat(total).hasSize(COLUMNAS).startsWith("Total").endsWith("$1,234.50");
	}

	// ------------------------------------------------------------- saneado

	@Test
	void losCaracteresFueraDeCp858SeSustituyenPorPregunta() {
		TicketDoc raro = new TicketDoc(documentoEjemplo().folio(), "13/12/2026", "10:30",
				null, documentoEjemplo().negocio(),
				"Zoë 😀 “comillas” — guión…", "5551234567", null,
				"Ana López", "Recibida", documentoEjemplo().lineas(), "$124.00", "$19.84", 0L,
				null, null, null, 0);

		String texto = renderizador.texto(raro, TicketCopy.CLIENTE);

		// Emoji (un solo signo), comillas curvas, guion largo y elipsis.
		assertThat(texto).contains("Cliente: Zoë ? ?comillas? ? guión?");
		assertThat(texto).doesNotContain("😀").doesNotContain("“").doesNotContain("—")
			.doesNotContain("…");
		// Lo representable se conserva: lema y nombre del negocio.
		assertThat(texto).contains("Sintética", "Nosotros lo hacemos por ti");
	}

	@Test
	void normalizaNfcParaQueElAcentoSalgaCompuesto() {
		// "í" descompuesto: i + acento combinado U+0301.
		String clienteDescompuesto = "Mar" + "i" + "\u0301" + "a";
		TicketDoc descompuesto = new TicketDoc("LAV-2026-000001", "13/12/2026", "10:30",
				null, documentoEjemplo().negocio(), clienteDescompuesto, null, null,
				"Ana López", "Recibida", documentoEjemplo().lineas(), "$124.00", "$19.84", 0L,
				null, null, null, 0);

		String texto = renderizador.texto(descompuesto, TicketCopy.CLIENTE);

		// Sale compuesto: "í" de un solo código, sin residuo del combinado.
		assertThat(texto).contains("Cliente: María");
		assertThat(texto).doesNotContain("i" + "\u0301");
	}

	// --------------------------------------------------- gobernanza del ancho

	@Test
	void lasColumnasGobiernanElAnchoDisponible() {
		TicketDoc documento = documentoEjemplo();

		// 64 columnas (Font B): la descripción crece de29 a45.
		TicketRenderer ancho = new TicketRenderer(64);
		String en64 = ancho.lineas(documento, TicketCopy.CLIENTE).get(10).texto();
		assertThat(en64).hasSize(64);
		assertThat(en64.substring(0, 45)).startsWith("Lavado 6.2 kg");
		assertThat(en64.substring(46, 54)).isEqualTo("  6.2 kg");

		//48 (Font A): la descripción queda en29, como manda §11.2.
		String en48 = renderizador.lineas(documento, TicketCopy.CLIENTE).get(10).texto();
		assertThat(en48).hasSize(48);
		assertThat(en48.substring(0, 29)).startsWith("Lavado 6.2 kg");

		// Límites del ancho configurable.
		assertThat(new TicketRenderer(24).columnas()).isEqualTo(24);
		assertThatThrownBy(() -> new TicketRenderer(23))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("24");
	}

	@Test
	void ningunaLineaDesbordaLasColumnasEnNingunaCopia() {
		TicketDoc documento = documentoEjemplo();
		for (int columnas : new int[] { 24, 48, 64 }) {
			TicketRenderer otro = new TicketRenderer(columnas);
			for (TicketCopy copia : TicketCopy.values()) {
				for (TicketRenderer.Linea linea : otro.lineas(documento, copia)) {
					int maximo = linea.destacada() ? columnas / 2 : columnas;
					assertThat(linea.texto()).as("%s a %d columnas", copia, columnas)
						.hasSizeLessThanOrEqualTo(maximo);
				}
			}
		}
	}

	// ------------------------------------------------------------- extras

	@Test
	void laReimpresionSeMarcaEnLasTresCopias() {
		TicketDoc reimprimida = documentoEjemplo().conReimpresion("REIMPRESIÓN N.º 2", 2);

		for (TicketCopy copia : TicketCopy.values()) {
			assertThat(renderizador.texto(reimprimida, copia))
				.contains("REIMPRESIÓN N.º 2");
		}
		assertThat(renderizador.texto(documentoEjemplo(), TicketCopy.CLIENTE))
			.doesNotContain("REIMPRESIÓN");
	}

	@Test
	void elDomicilioNoSeMuestraCuandoElCargoEsCero() {
		TicketDoc sinDomicilio = new TicketDoc(documentoEjemplo().folio(), "13/12/2026",
				"10:30", null, documentoEjemplo().negocio(), "María Fernández", null, null,
				"Ana López", "Recibida", documentoEjemplo().lineas(), "$124.00", "$19.84", 0L,
				null, null, null, 0);

		for (TicketCopy copia : TicketCopy.values()) {
			assertThat(renderizador.texto(sinDomicilio, copia))
				.doesNotContain("Servicio a domicilio");
		}
	}

	// --------------------------------------------------------------- apoyo

	private static List<String> textosDe(List<TicketRenderer.Linea> lineas) {
		return lineas.stream().map(TicketRenderer.Linea::texto).toList();
	}

	/** Documento canónico con los tres planos, domicilio y datos sintéticos. */
	private static TicketDoc documentoEjemplo() {
		return new TicketDoc("LAV-2026-000001", "13/12/2026", "10:30", "15/12/2026",
				new TicketDoc.Negocio("Lava Limpia Sintética", "Calle Ejemplo #000",
						"0000000000", "Nosotros lo hacemos por ti"),
				"María Fernández", "5551234567", "Calle Sintética #10", "Ana López",
				"Recibida",
				List.of(new TicketDoc.Linea("Lavado 6.2 kg", "6.2 kg", "$124.00")),
				"$124.00", "$19.84", 8100L, null, new TicketDoc.Planchado(3, 1, 0), null, 0);
	}

	/** El mismo documento con otra línea de servicio, sin domicilio. */
	private static TicketDoc documentoConLinea(String descripcion, String cantidad,
			String subtotal) {
		TicketDoc base = documentoEjemplo();
		return new TicketDoc(base.folio(), base.fecha(), base.hora(), base.fechaEntrega(),
				base.negocio(), base.clienteNombre(), null, null, base.operador(),
				base.estado(),
				List.of(new TicketDoc.Linea(descripcion, cantidad, subtotal)), base.total(),
				base.iva(), 0L, null, null, null, 0);
	}

	/**
	 * Documento con secado «por pesar en seco» y domicilio solo-entrega de
	 *5 km (ADR-056): total12400 +4100 = $165.00, IVA roundHalfUp(16500 × 16,
	 * 116) = $22.76.
	 */
	private static TicketDoc documentoPendiente() {
		return new TicketDoc("LAV-2026-000001", "13/12/2026", "10:30", "15/12/2026",
				new TicketDoc.Negocio("Lava Limpia Sintética", "Calle Ejemplo #000",
						"0000000000", "Nosotros lo hacemos por ti"),
				"María Fernández", "5551234567", "Calle Sintética #10", "Ana López",
				"Recibida",
				List.of(new TicketDoc.Linea("Lavado 6.2 kg", "6.2 kg", "$124.00"),
						new TicketDoc.Linea("Secado (por pesar en seco)", "Por pesar",
								"Por pesar")),
				"$165.00", "$22.76", 4100L, null, new TicketDoc.Planchado(0, 0, 0), null, 0);
	}

}
