package com.lavacontrol.catalogo;

import com.lavacontrol.audit.AuditoriaRepositoryFalso;
import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.audit.EventoAuditoria;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.RelojSistema;
import com.lavacontrol.shared.ValidacionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Reglas de guardado de la tabla de tramos (ADR-049, spec §5.6): la tabla
 * completa se valida y se escribe de una vez; si algo no cierra (menos de 12
 * tramos, hueco, solape, precio en cero) no se escribe nada; solo el
 * administrador, con un único evento de auditoría con antes y después. La
 * monotonía <strong>no</strong> se exige: 10 = 12000 y 11 = 13500 es válido.
 * Cada regla se prueba en su caso normal, en su límite y en su caso inválido.
 */
class TramoServiceTest {

	private static final Instant AHORA = Instant.parse("2026-12-10T09:00:00Z");
	private static final ZoneId ZONA = ZoneId.of("America/Mexico_City");

	/** La tabla de la spec §5.6. */
	private static final long[] PRECIOS = {
			1500, 3000, 4500, 6000, 7500, 7000,
			8500, 10000, 11500, 12000, 13500, 12000};

	private TramoRepositoryFalso tramos;
	private CatalogoRepositoryFalso catalogo;
	private AuditoriaRepositoryFalso auditoria;
	private TramoService servicio;
	private long planchadoId;

	@BeforeEach
	void preparar() {
		tramos = new TramoRepositoryFalso();
		catalogo = new CatalogoRepositoryFalso();
		auditoria = new AuditoriaRepositoryFalso();
		servicio = new TramoService(tramos, catalogo,
				new AuditoriaService(auditoria, new RelojSistema(Clock.fixed(AHORA, ZONA))));
		planchadoId = catalogo.sembrar("PLANCHADO", "Planchado", TipoCalculo.POR_PIEZA, true,
				0, 0, CatalogoRepositoryFalso.variante(1, 1, "Normal", 0, true),
				CatalogoRepositoryFalso.variante(2, 1, "Grande", 0, true)).id();
	}

	// ----------------------------------------------------------- guardar

	@Test
	void guardarUnaTablaValidaEscribeLosDoceTramosYAuditaUnaVez() {
		servicio.guardar(planchadoId, preciosV7(), administrador());

		List<Tramo> guardados = tramos.listarPorServicio(planchadoId);
		assertThat(guardados).hasSize(12);
		assertThat(guardados).extracting(Tramo::desde)
			.containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
		assertThat(guardados).extracting(Tramo::precioTotalCentavos)
			.containsExactly(1500L, 3000L, 4500L, 6000L, 7500L, 7000L,
					8500L, 10000L, 11500L, 12000L, 13500L, 12000L);
		assertThat(guardados).allSatisfy(t -> {
			assertThat(t.desde()).isEqualTo(t.hasta());
			assertThat(t.activo()).isTrue();
		});

		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("SERVICIO_TRAMOS_ACTUALIZADOS");
			assertThat(evento.entidad()).isEqualTo("SERVICIO");
			assertThat(evento.entidadId()).isEqualTo(String.valueOf(planchadoId));
			assertThat(evento.actorId()).isEqualTo(7L);
			assertThat(evento.antes()).contains("\"tramos\":[]");
			assertThat(evento.despues()).contains("\"precio_total_centavos\":13500");
		});
	}

	@Test
	void guardarUnPrecioCambiadoActualizaSoloEseTramoYAuditaElAntesYElDespues() {
		tramos.sembrar(planchadoId, PRECIOS);
		List<String> precios = preciosV7();
		precios.set(2, "5000");

		servicio.guardar(planchadoId, precios, administrador());

		// Solo cambia el tramo 3: una escritura, ni más.
		assertThat(tramos.escrituras()).isOne();
		assertThat(tramos.listarPorServicio(planchadoId))
			.extracting(Tramo::precioTotalCentavos)
			.containsExactly(1500L, 3000L, 5000L, 6000L, 7500L, 7000L,
					8500L, 10000L, 11500L, 12000L, 13500L, 12000L);

		assertThat(auditoria.todasPorOrdenDeId()).singleElement().satisfies(evento -> {
			assertThat(evento.accion()).isEqualTo("SERVICIO_TRAMOS_ACTUALIZADOS");
			assertThat(evento.antes()).contains("\"precio_total_centavos\":4500");
			assertThat(evento.despues()).contains("\"precio_total_centavos\":5000");
		});
	}

	@Test
	void guardarUnaTablaDeOnceFilasSeRechazaSinEscribir() {
		tramos.sembrar(planchadoId, PRECIOS);
		List<String> once = new ArrayList<>(preciosV7());
		once.remove(11);

		assertThatThrownBy(() -> servicio.guardar(planchadoId, once, administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey("tramos"));

		assertThat(tramos.escrituras()).isZero();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
		assertThat(tramos.listarPorServicio(planchadoId))
			.extracting(Tramo::precioTotalCentavos)
			.containsExactly(1500L, 3000L, 4500L, 6000L, 7500L, 7000L,
					8500L, 10000L, 11500L, 12000L, 13500L, 12000L);
	}

	@Test
	void guardarUnPrecioInvalidoSeRechazaSinEscribir() {
		assertRechazaYPrecio(0, "precios[0]");
		assertRechazaYPrecio(-500, "precios[1]");
		assertRechazaYPrecioTexto("abc", "precios[2]");
		assertRechazaYPrecioTexto("", "precios[3]");
		assertRechazaYPrecioTexto(null, "precios[4]");

		assertThat(tramos.escrituras()).isZero();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
		assertThat(tramos.listarPorServicio(planchadoId)).isEmpty();
	}

	@Test
	void guardarComoOperadorSeRechazaSinEscribir() {
		assertThatThrownBy(() -> servicio.guardar(planchadoId, preciosV7(), operador()))
			.isInstanceOf(AccessDeniedException.class);

		assertThat(tramos.escrituras()).isZero();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
		assertThat(tramos.listarPorServicio(planchadoId)).isEmpty();
	}

	@Test
	void guardarEnUnServicioInexistenteLanzaNoEncontrado() {
		assertThatThrownBy(() -> servicio.guardar(999, preciosV7(), administrador()))
			.isInstanceOf(NoEncontradoException.class);

		assertThat(tramos.escrituras()).isZero();
		assertThat(auditoria.todasPorOrdenDeId()).isEmpty();
	}

	@Test
	void guardarDesactivaLosTramosFueraDelRangoSinBorrarlos() {
		tramos.sembrar(planchadoId, PRECIOS);
		tramos.insertar(planchadoId, 13, 13, 9999, 13);

		servicio.guardar(planchadoId, preciosV7(), administrador());

		Tramo fuera = tramos.listarPorServicio(planchadoId).stream()
			.filter(t -> t.desde() == 13)
			.findFirst()
			.orElseThrow();
		assertThat(fuera.activo()).isFalse();
		assertThat(fuera.precioTotalCentavos()).isEqualTo(9999);
	}

	@Test
	void guardarNormalizaUnTramoViejoConRangoMultiUnidad() {
		// Una fila vieja que cubre 1..12: sin normalizar, su precio se aplicaría
		// a todas las unidades (el cálculo busca la primera coincidencia).
		tramos.insertar(planchadoId, 1, 12, 9999, 1);
		for (int unidades = 2; unidades <= 12; unidades++) {
			tramos.insertar(planchadoId, unidades, unidades, 100, unidades);
		}

		servicio.guardar(planchadoId, preciosV7(), administrador());

		List<Tramo> tabla = tramos.listarPorServicio(planchadoId);
		assertThat(tabla).hasSize(12);
		assertThat(tabla).allSatisfy(t -> {
			assertThat(t.desde()).isEqualTo(t.hasta());
			assertThat(t.orden()).isEqualTo(t.desde());
		});
		assertThat(tabla).extracting(Tramo::precioTotalCentavos)
			.containsExactly(1500L, 3000L, 4500L, 6000L, 7500L, 7000L,
					8500L, 10000L, 11500L, 12000L, 13500L, 12000L);
	}

	// -------------------------------------------------------- validarTabla

	@Test
	void validarTablaAceptaLaTablaDeLaSpecSinExigirMonotonia() {
		// 10 = 12000, 11 = 13500 y 12 = 12000: la docena vuelve a bajar. Eso
		// es intencional y no es un error.
		assertThat(TramoService.validarTabla(tablaV7())).isEmpty();
	}

	@Test
	void validarTablaRechazaMenosDeDoceFilas() {
		assertThat(TramoService.validarTabla(tablaV7().subList(0, 11)))
			.containsOnlyKeys("tramos");
		assertThat(TramoService.validarTabla(List.of())).containsOnlyKeys("tramos");
		assertThat(TramoService.validarTabla(null)).containsOnlyKeys("tramos");
	}

	@Test
	void validarTablaRechazaHuecosYSolapes() {
		// Hueco en 5 (más solapes en 6 y 7): 12 filas que no cubren 1..12.
		List<Tramo> conHueco = tablaDe(new int[][]{
				{1, 1}, {2, 2}, {3, 3}, {4, 4}, {6, 7}, {6, 6},
				{7, 7}, {8, 8}, {9, 9}, {10, 10}, {11, 11}, {12, 12}});
		assertThat(TramoService.validarTabla(conHueco)).containsOnlyKeys("tramos");

		// Solape puro: las 12 unidades cubiertas, pero la 4 en dos filas.
		List<Tramo> conSolape = tablaDe(new int[][]{
				{1, 1}, {2, 2}, {3, 4}, {4, 4}, {5, 5}, {6, 6},
				{7, 7}, {8, 8}, {9, 9}, {10, 10}, {11, 11}, {12, 12}});
		assertThat(TramoService.validarTabla(conSolape)).containsOnlyKeys("tramos");
	}

	@Test
	void validarTablaRechazaRangosMalformados() {
		assertThat(TramoService.validarTabla(tablaDe(new int[][]{
				{2, 1}, {2, 2}, {3, 3}, {4, 4}, {5, 5}, {6, 6},
				{7, 7}, {8, 8}, {9, 9}, {10, 10}, {11, 11}, {12, 12}})))
			.containsOnlyKeys("tramos");

		assertThat(TramoService.validarTabla(tablaDe(new int[][]{
				{13, 13}, {2, 2}, {3, 3}, {4, 4}, {5, 5}, {6, 6},
				{7, 7}, {8, 8}, {9, 9}, {10, 10}, {11, 11}, {12, 12}})))
			.containsOnlyKeys("tramos");

		assertThat(TramoService.validarTabla(tablaDe(new int[][]{
				{0, 1}, {2, 2}, {3, 3}, {4, 4}, {5, 5}, {6, 6},
				{7, 7}, {8, 8}, {9, 9}, {10, 10}, {11, 11}, {12, 12}})))
			.containsOnlyKeys("tramos");
	}

	@Test
	void validarTablaRechazaUnaFilaNula() {
		List<Tramo> conNula = tablaV7();
		conNula.set(5, null);

		assertThat(TramoService.validarTabla(conNula)).containsOnlyKeys("tramos");
	}

	@Test
	void validarTablaMarcaElPrecioEnCeroComoErrorDeLaFila() {
		List<Tramo> conCero = tablaV7();
		conCero.set(4, new Tramo(5, 1, 5, 5, 0, true, 5));

		assertThat(TramoService.validarTabla(conCero))
			.containsOnlyKeys("precios[4]")
			.containsEntry("precios[4]", "El precio debe ser mayor que cero.");
	}

	// ---------------------------------------------------------------- apoyo

	/** El rechazo de un precio invalido, sin escribir ni auditar nada. */
	private void assertRechazaYPrecio(long precio, String clave) {
		assertRechazaYPrecioTexto(String.valueOf(precio), clave);
	}

	private void assertRechazaYPrecioTexto(String precio, String clave) {
		List<String> precios = preciosV7();
		precios.set(claveIndex(clave), precio);

		assertThatThrownBy(() -> servicio.guardar(planchadoId, precios, administrador()))
			.isInstanceOf(ValidacionException.class)
			.satisfies(e -> assertThat(((ValidacionException) e).errores())
				.containsKey(clave));
	}

	private static int claveIndex(String clave) {
		return Integer.parseInt(clave.substring("precios[".length(), clave.length() - 1));
	}

	private static List<String> preciosV7() {
		return new ArrayList<>(List.of("1500", "3000", "4500", "6000", "7500", "7000",
				"8500", "10000", "11500", "12000", "13500", "12000"));
	}

	private static List<Tramo> tablaV7() {
		List<Tramo> tabla = new ArrayList<>(PRECIOS.length);
		for (int i = 0; i < PRECIOS.length; i++) {
			tabla.add(new Tramo(i + 1, 1, i + 1, i + 1, PRECIOS[i], true, i + 1));
		}
		return tabla;
	}

	private static List<Tramo> tablaDe(int[][] rangos) {
		List<Tramo> tabla = new ArrayList<>(rangos.length);
		for (int i = 0; i < rangos.length; i++) {
			tabla.add(new Tramo(i + 1, 1, rangos[i][0], rangos[i][1], 1500, true, i + 1));
		}
		return tabla;
	}

	private static Usuario administrador() {
		return usuario(Rol.ADMINISTRADOR);
	}

	private static Usuario operador() {
		return usuario(Rol.OPERADOR);
	}

	private static Usuario usuario(Rol rol) {
		return new Usuario(7, "duenio", "hash", "Dueño", rol, true, AHORA, AHORA);
	}

}
