package com.lavacontrol.catalogo;

import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Doble en memoria de {@link CatalogoRepository} para las pruebas de unidad de
 * {@link CatalogoService}. Reproduce lo justo para las reglas: el catálogo se
 * agrupa por servicio, nada se borra y un nombre de variante repetido dentro
 * del mismo servicio falla como lo haría el índice único de SQLite. Los tramos
 * se siembran aparte y viajan con el servicio (ADR-049).
 */
public class CatalogoRepositoryFalso implements CatalogoRepository {

	private final Map<Long, Servicio> servicios = new LinkedHashMap<>();
	private final Map<Long, VarianteServicio> variantes = new LinkedHashMap<>();
	private final Map<Long, List<Tramo>> tramos = new LinkedHashMap<>();
	private final java.util.List<Promocion> promociones = new java.util.ArrayList<>();
	private long ultimoServicioId;
	private long ultimaVarianteId;
	private int ultimoOrden;

	/** Siembra un servicio con sus variantes ya existentes. */
	public Servicio sembrar(String codigo, String nombre, TipoCalculo tipo, boolean activo,
			long minimoGramos, long minimoCentavos, VarianteServicio... delServicio) {
		long id = ++ultimoServicioId;
		Servicio servicio = new Servicio(id, codigo, nombre, tipo, minimoGramos, minimoCentavos,
				tipo == TipoCalculo.PRECIO_VARIABLE, false, activo, ++ultimoOrden,
				List.of(delServicio));
		servicios.put(id, servicio);
		for (VarianteServicio variante : delServicio) {
			variantes.put(variante.id(), variante);
			ultimaVarianteId = Math.max(ultimaVarianteId, variante.id());
		}
		return servicio;
	}

	/** Atajo para construir una variante de prueba (una unidad de tramo). */
	public static VarianteServicio variante(long id, long servicioId, String nombre, long precio,
			boolean activo) {
		return variante(id, servicioId, nombre, precio, activo, 1);
	}

	/** Variante de prueba con sus unidades de tramo (Grande = 2, ADR-049). */
	public static VarianteServicio variante(long id, long servicioId, String nombre, long precio,
			boolean activo, int unidadesTramo) {
		return new VarianteServicio(id, servicioId, nombre, precio, null, false, false, activo,
				unidadesTramo);
	}

	/**
	 * Siembra la tabla de tramos de un servicio, como la que deja {@code V7}
	 * (ADR-049): una fila por unidad, de 1 a la cantidad indicada.
	 */
	public void sembrarTramos(long servicioId, long... precios) {
		List<Tramo> tabla = new ArrayList<>(precios.length);
		for (int i = 0; i < precios.length; i++) {
			tabla.add(new Tramo(i + 1, servicioId, i + 1, i + 1, precios[i], true, i + 1));
		}
		tramos.put(servicioId, tabla);
	}

	@Override
	public List<Servicio> todos() {
		return servicios.values().stream().map(this::conVariantes).toList();
	}

	@Override
	public Optional<Servicio> porId(long id) {
		return Optional.ofNullable(servicios.get(id)).map(this::conVariantes);
	}

	@Override
	public Optional<VarianteServicio> variantePorId(long id) {
		return Optional.ofNullable(variantes.get(id));
	}

	@Override
	public boolean existeCodigo(String codigo) {
		return servicios.values().stream().anyMatch(s -> s.codigo().equals(codigo));
	}

	@Override
	public int siguienteOrden() {
		return ++ultimoOrden;
	}

	@Override
	public long insertarServicio(String codigo, String nombre, TipoCalculo tipo,
			long minimoGramos, long minimoCentavos, boolean requiereAutorizacion, boolean activo,
			int orden) {
		long id = ++ultimoServicioId;
		servicios.put(id, new Servicio(id, codigo, nombre, tipo, minimoGramos, minimoCentavos,
				requiereAutorizacion, false, activo, orden, List.of()));
		return id;
	}

	@Override
	public void actualizarServicio(long id, String nombre, long minimoGramos,
			long minimoCentavos) {
		Servicio actual = servicios.get(id);
		servicios.put(id, new Servicio(actual.id(), actual.codigo(), nombre, actual.tipo(),
				minimoGramos, minimoCentavos, actual.requiereAutorizacion(),
				actual.permitePromocion(), actual.activo(), actual.orden(), List.of()));
	}

	@Override
	public void actualizarActivoServicio(long id, boolean activo) {
		Servicio actual = servicios.get(id);
		servicios.put(id, new Servicio(actual.id(), actual.codigo(), actual.nombre(),
				actual.tipo(), actual.minimoGramos(), actual.minimoCentavos(),
				actual.requiereAutorizacion(), actual.permitePromocion(), activo,
				actual.orden(), List.of()));
	}

	@Override
	public long insertarVariante(long servicioId, String nombre, long precioCentavos,
			Long precioComisionCentavos, boolean esGrande, boolean esExtraGrande,
			boolean activo) {
		boolean repetida = variantes.values().stream()
			.anyMatch(v -> v.servicioId() == servicioId && v.nombre().equals(nombre));
		if (repetida) {
			throw new DuplicateKeyException("variante repetida: " + nombre);
		}
		long id = ++ultimaVarianteId;
		variantes.put(id, new VarianteServicio(id, servicioId, nombre, precioCentavos,
				precioComisionCentavos, esGrande, esExtraGrande, activo));
		return id;
	}

	@Override
	public void actualizarVariante(long id, String nombre, long precioCentavos,
			Long precioComisionCentavos) {
		VarianteServicio actual = variantes.get(id);
		variantes.put(id, new VarianteServicio(id, actual.servicioId(), nombre, precioCentavos,
				precioComisionCentavos, actual.esGrande(), actual.esExtraGrande(),
				actual.activo(), actual.unidadesTramo()));
	}

	@Override
	public void actualizarActivoVariante(long id, boolean activo) {
		VarianteServicio actual = variantes.get(id);
		variantes.put(id, new VarianteServicio(id, actual.servicioId(), actual.nombre(),
				actual.precioCentavos(), actual.precioComisionCentavos(), actual.esGrande(),
				actual.esExtraGrande(), activo, actual.unidadesTramo()));
	}

	/** Promociones sembradas para las pruebas (vacío si no se siembra). */
	public void sembrarPromocion(Promocion promocion) {
		promociones.add(promocion);
	}

	@Override
	public java.util.Optional<Promocion> promocionActiva(long servicioId, int diaSemana,
			java.time.LocalDate fecha) {
		return promociones.stream()
			.filter(p -> p.servicioId() == servicioId && p.diaSemana() == diaSemana
					&& p.vigenteEn(fecha))
			.findFirst();
	}

	@Override
	public java.util.Optional<Promocion> promocionPorId(long id) {
		return promociones.stream().filter(p -> p.id() == id).findFirst();
	}

	private Servicio conVariantes(Servicio servicio) {
		List<VarianteServicio> propias = variantes.values().stream()
			.filter(v -> v.servicioId() == servicio.id())
			.toList();
		return new Servicio(servicio.id(), servicio.codigo(), servicio.nombre(),
				servicio.tipo(), servicio.minimoGramos(), servicio.minimoCentavos(),
				servicio.requiereAutorizacion(), servicio.permitePromocion(),
				servicio.activo(), servicio.orden(), propias,
				tramos.getOrDefault(servicio.id(), List.of()));
	}

}
