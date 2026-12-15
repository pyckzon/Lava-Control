package com.lavacontrol.order.web;

import com.lavacontrol.catalogo.Servicio;
import com.lavacontrol.catalogo.TipoCalculo;
import com.lavacontrol.catalogo.VarianteServicio;
import com.lavacontrol.shared.web.Formato;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Botones de captura derivados del catálogo <strong>vendible()</strong>
 * (ADR-055): sin recompilar, un servicio nuevo aparece solo. Nivel 1: los
 * grupos por prefijo de código —Lavado, Planchado, Secado, Costura— más el
 * residual «Otros servicios» solo si tiene vendibles; un grupo sin
 * vendibles no se renderiza.
 *
 * <p>Gramática por tipo del nivel 2/3: {@code POR_KG} abre su panel de
 * kilos y cargas; una pieza con una sola variante agrega <strong>+1
 * instantáneo</strong>; con más de una variante abre el nivel 3 con un
 * botón por variante (+1); {@code PRECIO_VARIABLE} abre el panel de
 * concepto y costo. El domicilio no es un botón del menú: su botón inferior
 * es aparte (ADR-055).</p>
 */
public final class MenuBotones {

	private static final Formato FORMATO = new Formato();

	/** Servicios del grupo «Lavado» (código exacto, spec §5.1). */
	private static final Set<String> CODIGOS_LAVADO = Set.of("LAVADO", "EXPRESS", "EDREDON",
			"EDRECOLCHA", "COBERTOR", "TENIS", "CHAMARRA", "ALMOHADA", "TAPETE", "MOCHILA");

	private static final String GRUPO_LAVADO = "lavado";
	private static final String GRUPO_PLANCHADO = "planchado";
	private static final String GRUPO_SECADO = "secado";
	private static final String GRUPO_COSTURA = "costura";
	private static final String GRUPO_OTROS = "otros";

	/** Acción del nivel 2 para un servicio. */
	public enum Accion {

		/** Panel de kilos y cargas con «Agregar» ({@code POR_KG}). */
		KILOS,
		/** Panel de concepto y costo ({@code PRECIO_VARIABLE}). */
		VARIABLE,
		/** +1 instantáneo: una sola variante vendible. */
		DIRECTO,
		/** Nivel 3: un botón (+1) por variante vendible. */
		VARIANTES

	}

	/** Nivel 1: un grupo con sus servicios, en orden de catálogo. */
	public record Grupo(String clave, String nombre, List<ServicioMenu> servicios) {
	}

	/** Servicio del nivel 2, con su gramática y, si aplica, sus variantes. */
	public record ServicioMenu(long id, String codigo, String nombre, Accion accion,
			String ayuda, String etiquetaPeso, Long varianteId, String grupo,
			List<VarianteMenu> variantes) {

		public boolean esDirecto() {
			return accion == Accion.DIRECTO;
		}

		public boolean esKilos() {
			return accion == Accion.KILOS;
		}

		public boolean esVariable() {
			return accion == Accion.VARIABLE;
		}

		public boolean esVariantes() {
			return accion == Accion.VARIANTES;
		}

	}

	/** Variante del nivel 3; su botón agrega +1 a la nota. */
	public record VarianteMenu(long id, String nombre) {
	}

	private final Map<Long, Servicio> indice;
	private final List<Servicio> vendibles;

	public MenuBotones(List<Servicio> catalogo) {
		Map<Long, Servicio> idx = new LinkedHashMap<>();
		for (Servicio servicio : catalogo) {
			idx.put(servicio.id(), servicio);
		}
		this.indice = idx;
		// El domicilio no entra al menú: su botón es el de abajo (ADR-055).
		this.vendibles = catalogo.stream()
			.filter(Servicio::vendible)
			.filter(servicio -> servicio.tipo() != TipoCalculo.DOMICILIO_KM)
			.sorted((a, b) -> Integer.compare(a.orden(), b.orden()))
			.toList();
	}

	/** Nivel 1: los grupos con al menos un vendible, en orden fijo. */
	public List<Grupo> grupos() {
		Map<String, List<ServicioMenu>> porGrupo = new LinkedHashMap<>();
		porGrupo.put(GRUPO_LAVADO, new ArrayList<>());
		porGrupo.put(GRUPO_PLANCHADO, new ArrayList<>());
		porGrupo.put(GRUPO_SECADO, new ArrayList<>());
		porGrupo.put(GRUPO_COSTURA, new ArrayList<>());
		porGrupo.put(GRUPO_OTROS, new ArrayList<>());
		for (Servicio servicio : vendibles) {
			porGrupo.get(claveDe(servicio)).add(menuDe(servicio));
		}
		List<Grupo> grupos = new ArrayList<>();
		agregar(grupos, porGrupo, GRUPO_LAVADO, "Lavado");
		agregar(grupos, porGrupo, GRUPO_PLANCHADO, "Planchado");
		agregar(grupos, porGrupo, GRUPO_SECADO, "Secado");
		agregar(grupos, porGrupo, GRUPO_COSTURA, "Costura");
		agregar(grupos, porGrupo, GRUPO_OTROS, "Otros servicios");
		return grupos;
	}

	/** Nivel 2: los servicios de un grupo, en orden de catálogo. */
	public List<ServicioMenu> servicios(String grupo) {
		List<ServicioMenu> servicios = new ArrayList<>();
		for (Servicio servicio : vendibles) {
			if (claveDe(servicio).equals(grupo)) {
				servicios.add(menuDe(servicio));
			}
		}
		return servicios;
	}

	/** El servicio del nivel 2/3; vacío si no está vendible. */
	public ServicioMenu servicio(long id) {
		Servicio servicio = indice.get(id);
		if (servicio == null || !servicio.vendible()
				|| servicio.tipo() == TipoCalculo.DOMICILIO_KM) {
			return null;
		}
		return menuDe(servicio);
	}

	// -------------------------------------------------------------- apoyo

	private static void agregar(List<Grupo> grupos, Map<String, List<ServicioMenu>> porGrupo,
			String clave, String nombre) {
		List<ServicioMenu> servicios = porGrupo.get(clave);
		if (!servicios.isEmpty()) {
			grupos.add(new Grupo(clave, nombre, List.copyOf(servicios)));
		}
	}

	/** La gramática del servicio: su acción de nivel 2 y sus datos de panel. */
	private ServicioMenu menuDe(Servicio servicio) {
		Accion accion;
		Long varianteId = null;
		List<VarianteMenu> variantes = List.of();
		List<VarianteServicio> activas = servicio.variantes().stream()
			.filter(VarianteServicio::activo)
			.toList();
		if (servicio.tipo() == TipoCalculo.POR_KG) {
			accion = Accion.KILOS;
			// Solo una variante vendible puede ser la variante por defecto
			// del panel de kilos: una activa con precio 0 no se cobra.
			varianteId = servicio.variantes().stream()
				.filter(VarianteServicio::vendible)
				.map(VarianteServicio::id)
				.findFirst()
				.orElse(null);
		}
		else if (servicio.tipo() == TipoCalculo.PRECIO_VARIABLE) {
			accion = Accion.VARIABLE;
		}
		else if (!servicio.tramos().isEmpty()) {
			// Servicio con tramos (planchado): nivel 3 con +1 por variante,
			// Normal y Grande (ADR-055).
			accion = Accion.VARIANTES;
			variantes = aVariantes(activas);
		}
		else if (activas.size() == 1) {
			accion = Accion.DIRECTO;
			varianteId = activas.get(0).id();
		}
		else {
			accion = Accion.VARIANTES;
			variantes = aVariantes(activas);
		}
		return new ServicioMenu(servicio.id(), servicio.codigo(), servicio.nombre(), accion,
				ayudaDe(servicio), etiquetaPesoDe(servicio), varianteId,
				claveDe(servicio), variantes);
	}

	private static List<VarianteMenu> aVariantes(List<VarianteServicio> activas) {
		List<VarianteMenu> variantes = new ArrayList<>(activas.size());
		for (VarianteServicio variante : activas) {
			variantes.add(new VarianteMenu(variante.id(), variante.nombre()));
		}
		return List.copyOf(variantes);
	}

	/** Ayuda del panel de kilos: mínimo de peso o de cobro (spec §7.2). */
	private static String ayudaDe(Servicio servicio) {
		if (servicio.minimoGramos() > 0) {
			return "Se cobra un mínimo de " + FORMATO.kilogramos(servicio.minimoGramos()) + ".";
		}
		if (servicio.minimoCentavos() > 0) {
			return "Peso ya seco; se cobra un mínimo de "
					+ FORMATO.pesos(servicio.minimoCentavos()) + ".";
		}
		return "";
	}

	/** Etiqueta del campo de kilos: «Peso ya seco (kg)» en el secado. */
	private static String etiquetaPesoDe(Servicio servicio) {
		return servicio.minimoCentavos() > 0 ? "Peso ya seco (kg)" : "Kilos";
	}

	/** El grupo del servicio por su código (spec §5.1; ADR-055). */
	private static String claveDe(Servicio servicio) {
		String codigo = servicio.codigo();
		if (CODIGOS_LAVADO.contains(codigo)) {
			return GRUPO_LAVADO;
		}
		if (codigo.startsWith("PLANCHADO")) {
			return GRUPO_PLANCHADO;
		}
		if (codigo.equals("SECADO")) {
			return GRUPO_SECADO;
		}
		if (codigo.equals("COSTURA")) {
			return GRUPO_COSTURA;
		}
		return GRUPO_OTROS;
	}

}
