package com.lavacontrol.ticket;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Renderizador de texto puro (spec §11.2 y §16.4): retícula de 48 columnas
 * con importes a la derecha, truncado con {@code ...} ASCII, las tres copias
 * con sus contenidos y el saneado a CP858. Sin I/O: todo se compara contra
 * texto esperado escrito a mano.
 */
class TicketRendererTest {

	private static final int COLUMNAS = 48;

	private final TicketRenderer renderizador = new TicketRenderer(COLUMNAS);

	// ------------------------------------------------------------- golden

	@Test
	void laCopiaClienteRespetaLaRetriculaDe48ColumnasConAcentosEImportes() {
		String esperado = String.join("\n",
				" ".repeat(13) + "Lava Limpia Sintética",
				" ".repeat(15) + "Calle Ejemplo #000",
				" ".repeat(15) + "Tel. 000 000 0000",
				" ".repeat(10) + "\"Nosotros lo hacemos por ti\"",
				"-".repeat(COLUMNAS),
				"Folio: LAV-2026-000001",
				"Fecha: 13/12/2026",
				"Cliente: María Fernández",
				"Tel: 555 123 4567",
				"-".repeat(COLUMNAS),
				"Lavado 6.2 kg" + " ".repeat(17) + "  6.2 kg" + " " + "  $124.00",
				"-".repeat(COLUMNAS),
				"Total" + " ".repeat(34) + "  $124.00",
				"IVA incluido 16%: $19.84",
				"Recoger con este ticket.");

		assertThat(renderizador.texto(documentoEjemplo(), TicketCopy.CLIENTE))
			.isEqualTo(esperado);
	}

	@Test
	void laCopiaControlAgregaOperadorHoraEstadoNotasYDetalleDePlanchado() {
		List<TicketRenderer.Linea> lineas = renderizador.lineas(documentoEjemplo(),
				TicketCopy.CONTROL);

		assertThat(textosDe(lineas)).contains("Hora: 10:30", "Operador: Ana López",
				"Estado: Recibida", "Notas: Recoger antes del viernes",
				"Planchado: normal 3, grande 1, especial 0");
		// Como la del cliente, pero sin la leyenda de recoger.
		assertThat(textosDe(lineas)).contains("IVA incluido 16%: $19.84")
			.doesNotContain("Recoger con este ticket.");
		// El folio sale grande (plan §5.8) y sin relleno: lo centra el adaptador.
		TicketRenderer.Linea folio = lineas.get(5);
		assertThat(folio.destacada()).isTrue();
		assertThat(folio.texto()).isEqualTo("Folio: LAV-2026-000001");
	}

	@Test
	void laCopiaCanastaNoImprimeNingunImporte() {
		List<TicketRenderer.Linea> lineas = renderizador.lineas(documentoEjemplo(),
				TicketCopy.CANASTA);
		String texto = String.join("\n", textosDe(lineas));

		assertThat(texto).doesNotContain("$");
		assertThat(texto).doesNotContain("Total");
		assertThat(texto).doesNotContain("IVA");
		// Sin fecha de creación, pero con la estimada y la casilla (§11.1).
		assertThat(texto).doesNotContain("Fecha: 13/12/2026");
		assertThat(textosDe(lineas)).contains("Fecha estimada: 15/12/2026",
				"[ ] Entregado", "Observaciones: Sin manchas");

		// Folio a doble ancho, centrado por el adaptador (24 efectivas).
		TicketRenderer.Linea folio = lineas.get(5);
		assertThat(folio.destacada()).isTrue();
		assertThat(folio.texto()).isEqualTo("LAV-2026-000001");
		// El cliente y sus servicios siguen presentes, sin precio.
		assertThat(textosDe(lineas)).contains("Cliente: María Fernández");
		assertThat(textosDe(lineas).get(9)).startsWith("Lavado 6.2 kg").hasSize(48);
	}

	// -------------------------------------------------- truncado y alineación

	@Test
	void laDescripcionLargaSeTruncaConPuntosSinDesalinearElImporte() {
		TicketDoc documento = documentoEjemplo();
		TicketDoc conDescripcionLarga = new TicketDoc(documento.folio(), documento.fecha(),
				documento.hora(), documento.negocio(), documento.clienteNombre(),
				documento.clienteTelefono(), documento.operador(), documento.estado(),
				List.of(new TicketDoc.Linea("Lavado de cobijas y sábanas muy grandes",
						"6.2 kg", "$124.00")),
				documento.total(), documento.iva(), null, null, null, null, null, 0);

		String linea = renderizador.lineas(conDescripcionLarga, TicketCopy.CLIENTE).get(10)
			.texto();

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
				documento.negocio(), documento.clienteNombre(), documento.clienteTelefono(),
				documento.operador(), documento.estado(), documento.lineas(), "$1,234.50",
				documento.iva(), null, null, null, null, null, 0);

		String total = renderizador.lineas(caro, TicketCopy.CLIENTE).get(12).texto();

		assertThat(total).hasSize(COLUMNAS).startsWith("Total").endsWith("$1,234.50");
	}

	// ------------------------------------------------------------- saneado

	@Test
	void losCaracteresFueraDeCp858SeSustituyenPorPregunta() {
		TicketDoc documento = documentoEjemplo();
		TicketDoc raro = new TicketDoc(documento.folio(), documento.fecha(), documento.hora(),
				documento.negocio(), "Zoë 😀 “comillas” — guión…", documento.clienteTelefono(),
				documento.operador(), documento.estado(), documento.lineas(), documento.total(),
				documento.iva(), null, null, null, null, null, 0);

		String texto = renderizador.texto(raro, TicketCopy.CLIENTE);

		// Emoji (un solo signo), comillas curvas, guion largo y elipsis.
		assertThat(texto).contains("Zoë ? ?comillas? ? guión?");
		assertThat(texto).doesNotContain("😀").doesNotContain("“").doesNotContain("—")
			.doesNotContain("…");
		// Lo representable se conserva: ë del cliente, acentos y lema.
		assertThat(texto).contains("Zoë", "Sintética", "Nosotros lo hacemos por ti");
	}

	@Test
	void normalizaNfcParaQueElAcentoSalgaCompuesto() {
		TicketDoc documento = documentoEjemplo();
		// "í" descompuesto: i + acento combinado U+0301.
		String clienteDescompuesto = "Mar" + "i" + "\u0301" + "a";
		TicketDoc descompuesto = new TicketDoc(documento.folio(), documento.fecha(),
				documento.hora(), documento.negocio(), clienteDescompuesto,
				documento.clienteTelefono(), documento.operador(), documento.estado(),
				documento.lineas(), documento.total(), documento.iva(), null, null, null, null, null, 0);

		String texto = renderizador.texto(descompuesto, TicketCopy.CLIENTE);

		// Sale compuesto: "í" de un solo código, sin residuo del combinado.
		assertThat(texto).contains("Cliente: María");
		assertThat(texto).doesNotContain("i" + "\u0301");
	}

	// --------------------------------------------------- gobernanza del ancho

	@Test
	void lasColumnasGobiernanElAnchoDisponible() {
		TicketDoc documento = documentoEjemplo();

		// 64 columnas (Font B): la descripción crece de 29 a 45.
		TicketRenderer ancho = new TicketRenderer(64);
		String en64 = ancho.lineas(documento, TicketCopy.CLIENTE).get(10).texto();
		assertThat(en64).hasSize(64);
		assertThat(en64.substring(0, 45)).startsWith("Lavado 6.2 kg");
		assertThat(en64.substring(46, 54)).isEqualTo("  6.2 kg");

		// 48 (Font A): la descripción queda en 29, como manda §11.2.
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

	// ------------------------------------------------------------- reimpresión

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

	// --------------------------------------------------------------- apoyo

	private static List<String> textosDe(List<TicketRenderer.Linea> lineas) {
		return lineas.stream().map(TicketRenderer.Linea::texto).toList();
	}

	/** Documento canónico con los tres planos y datos sintéticos. */
	private static TicketDoc documentoEjemplo() {
		return new TicketDoc("LAV-2026-000001", "13/12/2026", "10:30",
				new TicketDoc.Negocio("Lava Limpia Sintética", "Calle Ejemplo #000",
						"000 000 0000", "Nosotros lo hacemos por ti"),
				"María Fernández", "555 123 4567", "Ana López", "Recibida",
				List.of(new TicketDoc.Linea("Lavado 6.2 kg", "6.2 kg", "$124.00")),
				"$124.00", "$19.84", "Recoger antes del viernes",
				new TicketDoc.Planchado(3, 1, 0), "Sin manchas", "15/12/2026", null, 0);
	}

}
