package com.lavacontrol.catalogo;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.ConflictoException;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reglas del catálogo administrable (ADR-046, spec §5.4): alta con código
 * derivado del nombre, validación de precios, regla de venta, baja lógica
 * (nada se borra) y auditoría de cada cambio con el antes y el después en
 * JSON canónico.
 *
 * <p>Toda escritura exige el rol Administrador <strong>dentro</strong> del
 * servicio, además de la matriz de {@code SecurityConfig}: defensa en
 * profundidad, por si una ruta futura olvida declarar el rol.</p>
 */
@Service
public class CatalogoService {

	static final String ENTIDAD_SERVICIO = "SERVICIO";
	static final String ENTIDAD_VARIANTE = "VARIANTE";

	static final int LIMITE_NOMBRE = 60;
	static final int LIMITE_NOMBRE_VARIANTE = 60;
	/** Tope de precio y comisión, en centavos (spec §5.4). */
	public static final long PRECIO_MAXIMO = 100_000L;
	static final int LIMITE_CODIGO = 40;

	/**
	 * Mensajes de rango, en centavos, construidos una sola vez desde
	 * {@link #PRECIO_MAXIMO}. Los reexpresa en pesos la capa web
	 * ({@code CapturaPesos}), que es quien los pinta: aquí nadie habla de la
	 * unidad con la que captura el usuario (revisión L2).
	 */
	public static final String RANGO_PRECIO = "El precio debe estar entre 0 y "
			+ PRECIO_MAXIMO + " centavos.";

	/** Igual que {@link #RANGO_PRECIO}, para la comisión a la empleada. */
	public static final String RANGO_COMISION = "La comisión debe estar entre 0 y "
			+ PRECIO_MAXIMO + " centavos.";

	/**
	 * Motivo por el que un servicio sin precio no se activa, en minúscula y
	 * sin punto: la capa web lo encadena detrás del nombre del servicio
	 * («No se puede activar "X": agregue un precio antes.») y aquí se
	 * publica como frase completa (revisión L6).
	 */
	public static final String MOTIVO_SIN_PRECIO = "agregue un precio antes";

	/** Intentos de inserto del servicio ante una colisión de código. */
	static final int MAX_INTENTOS = 3;

	private static final String OBLIGATORIO = "Este campo es obligatorio.";
	private static final String NO_NUMERICO = "Debe ser un número entero.";

	private final CatalogoRepository repositorio;
	private final AuditoriaService auditoria;

	public CatalogoService(CatalogoRepository repositorio, AuditoriaService auditoria) {
		this.repositorio = Objects.requireNonNull(repositorio, "el repositorio no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
	}

	// ------------------------------------------------------------- lecturas

	/** El catálogo completo para {@code /catalogo}, variantes incluidas. */
	public List<Servicio> todos() {
		return repositorio.todos();
	}

	/**
	 * Solo lo que se puede vender: lo que ve el operador en la captura de la
	 * orden. Los borradores y los inactivos quedan fuera.
	 */
	public List<Servicio> vendibles() {
		return repositorio.todos().stream().filter(Servicio::vendible).toList();
	}

	public Optional<Servicio> porId(long id) {
		return repositorio.porId(id);
	}

	/**
	 * Promoción vigente del servicio en la fecha dada (Fase 2): solo si el
	 * servicio la permite y existe una fila activa para ese día de semana.
	 */
	public Optional<Promocion> promocionVigente(Servicio servicio, java.time.LocalDate fecha) {
		if (!servicio.permitePromocion()) {
			return Optional.empty();
		}
		return repositorio.promocionActiva(servicio.id(), fecha.getDayOfWeek().getValue(),
				fecha);
	}

	/**
	 * Promoción persistida por id, sin exigir vigencia de hoy (edición en
	 * otro día: la promo ya aplicada se conserva, HIGH-1 de la revisión).
	 */
	public Optional<Promocion> promocionPorId(long id) {
		return repositorio.promocionPorId(id);
	}

	/**
	 * La regla de venta, expuesta para que otras pantallas la consulten: activo
	 * y cobrable, ya sea por precio de variante, por tipo variable o por tramos
	 * vigentes (ADR-049).
	 */
	public boolean esVendible(Servicio servicio) {
		Objects.requireNonNull(servicio, "el servicio no puede ser nulo");
		return servicio.vendible();
	}

	// ----------------------------------------------------------- escrituras

	/**
	 * Alta de un servicio. El código se deriva del nombre (mayúsculas, sin
	 * acentos, no alfanumérico a {@code _}) y no se edita después; si choca
	 * con uno existente se le agrega {@code _2}, {@code _3}….
	 *
	 * <p>El servicio nace activo: sin precio válido es un borrador, que se ve
	 * en {@code /catalogo} pero no aparece en la captura.</p>
	 *
	 * <p>La comprobación previa de {@code existeCodigo} deja hueco a una
	 * carrera (otra sesión insertando el mismo código), así que el inserto se
	 * reintenta con el siguiente sufijo disponible, como máximo
	 * {@value #MAX_INTENTOS} veces; si se agotan, {@link ConflictoException}
	 * y nunca un 500.</p>
	 *
	 * @return el id del servicio creado
	 */
	@Transactional
	public long crear(AltaServicio alta, Usuario actor) {
		exigirAdministrador(actor);
		exigirValida(alta);

		String nombre = recortar(alta.nombre());
		TipoCalculo tipo = TipoCalculo.valueOf(recortar(alta.tipo()));
		long minimoGramos = enteroYaValidado(alta.minimoGramos());
		long minimoCentavos = enteroYaValidado(alta.minimoCentavos());
		// Toda variante de precio variable queda sujeta a autorización: es la
		// misma regla que aplica a COSTURA en el catálogo inicial.
		boolean requiereAutorizacion = tipo == TipoCalculo.PRECIO_VARIABLE;

		CandidatoCodigo codigo = codigoDisponible(nombre);
		Inserto inserto = insertarConReintento(codigo, nombre, tipo, minimoGramos,
				minimoCentavos, requiereAutorizacion);

		auditoria.registrar(ENTIDAD_SERVICIO, String.valueOf(inserto.id()), "SERVICIO_CREADO",
				actor.id(), null, mapa(servicioCreado(inserto.id(), inserto.codigo(), nombre,
						tipo, minimoGramos, minimoCentavos, requiereAutorizacion)));

		if (alta.conVariante()) {
			agregarVariante(inserto.id(), recortar(alta.varianteNombre()),
					alta.variantePrecio(), alta.varianteComision(), actor);
		}
		return inserto.id();
	}

	/**
	 * Inserta el servicio; si el código ya fue tomado entre la comprobación y
	 * el inserto, repite con el siguiente sufijo, como máximo
	 * {@value #MAX_INTENTOS} intentos.
	 */
	private Inserto insertarConReintento(CandidatoCodigo codigo, String nombre, TipoCalculo tipo,
			long minimoGramos, long minimoCentavos, boolean requiereAutorizacion) {
		CandidatoCodigo candidato = codigo;
		DuplicateKeyException ultimoChoque = null;
		for (int intento = 1; intento <= MAX_INTENTOS; intento++) {
			try {
				long id = repositorio.insertarServicio(candidato.valor(), nombre, tipo,
						minimoGramos, minimoCentavos, requiereAutorizacion, true,
						repositorio.siguienteOrden());
				return new Inserto(id, candidato.valor());
			}
			catch (DuplicateKeyException e) {
				ultimoChoque = e;
				if (intento < MAX_INTENTOS) {
					candidato = siguienteCodigoLibre(candidato);
				}
			}
		}
		throw new ConflictoException(
				"No se pudo crear el servicio: el código ya está en uso.", ultimoChoque);
	}

	/** Lo que quedó escrito: el id y el código que realmente se insertó. */
	private record Inserto(long id, String codigo) {
	}

	/** Edición de nombre y mínimos; el código y el tipo no cambian nunca. */
	@Transactional
	public void editar(long id, String nombre, String minimoGramos, String minimoCentavos,
			Usuario actor) {
		exigirAdministrador(actor);
		Servicio actual = exigirServicio(id);

		Map<String, String> errores = new LinkedHashMap<>();
		String limpio = recortar(nombre);
		if (limpio.isEmpty()) {
			errores.put("nombre", OBLIGATORIO);
		}
		else if (limpio.length() > LIMITE_NOMBRE) {
			errores.put("nombre", "El nombre no puede exceder " + LIMITE_NOMBRE + " caracteres.");
		}
		Long gramos = enteroNoNegativo(minimoGramos, "minimoGramos", errores);
		Long centavos = enteroNoNegativo(minimoCentavos, "minimoCentavos", errores);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}

		repositorio.actualizarServicio(id, limpio, gramos, centavos);
		Servicio despues = new Servicio(actual.id(), actual.codigo(), limpio, actual.tipo(),
				gramos, centavos, actual.requiereAutorizacion(), actual.permitePromocion(),
				actual.activo(), actual.orden(), actual.variantes(), actual.tramos());
		auditoria.registrar(ENTIDAD_SERVICIO, String.valueOf(id), "SERVICIO_EDITADO", actor.id(),
				mapa(actual), mapa(despues));
	}

	/**
	 * Activación. Un servicio sin precio válido responde 422 con el motivo
	 * (spec §5.4) y un tipo no implementado también: nunca 500.
	 */
	@Transactional
	public void activar(long id, Usuario actor) {
		exigirAdministrador(actor);
		Servicio actual = exigirServicio(id);
		if (!actual.tipo().disponible()) {
			throw new ValidacionException(Map.of("tipo", actual.tipo().motivoNoDisponible()));
		}
		if (!actual.cobrable()) {
			// Mensaje en lenguaje del dueño (reporte UX); la regla es la misma.
			// La constante es la misma que encadena la capa web detrás del
			// nombre del servicio (revisión L6).
			throw new ValidacionException(Map.of("precio", frase(MOTIVO_SIN_PRECIO)));
		}
		if (actual.activo()) {
			return;
		}
		repositorio.actualizarActivoServicio(id, true);
		auditoria.registrar(ENTIDAD_SERVICIO, String.valueOf(id), "SERVICIO_EDITADO", actor.id(),
				mapa(actual), mapa(conActivo(actual, true)));
	}

	/** Baja lógica: el servicio sale de la captura y sigue en el historial. */
	@Transactional
	public void desactivar(long id, Usuario actor) {
		exigirAdministrador(actor);
		Servicio actual = exigirServicio(id);
		if (!actual.activo()) {
			return;
		}
		repositorio.actualizarActivoServicio(id, false);
		auditoria.registrar(ENTIDAD_SERVICIO, String.valueOf(id), "SERVICIO_DESACTIVADO",
				actor.id(), mapa(actual), mapa(conActivo(actual, false)));
	}

	/** Alta de variante con precio; el servicio queda vendible en el acto. */
	@Transactional
	public long agregarVariante(long servicioId, String nombre, String precioCentavos,
			String comisionCentavos, Usuario actor) {
		exigirAdministrador(actor);
		exigirServicio(servicioId);

		String limpio = recortar(nombre);
		Map<String, String> errores = new LinkedHashMap<>();
		validarVariante(limpio, precioCentavos, comisionCentavos, errores);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}
		long precio = enteroYaValidado(precioCentavos);
		Long comision = comisionYaValidada(comisionCentavos);

		long id;
		try {
			id = repositorio.insertarVariante(servicioId, limpio, precio, comision, false, false,
					true);
		}
		catch (DuplicateKeyException e) {
			throw new ConflictoException(
					"Ya existe una variante con ese nombre en este servicio.", e);
		}
		auditoria.registrar(ENTIDAD_VARIANTE, String.valueOf(id), "VARIANTE_CREADA", actor.id(),
				null, mapa(varianteCreada(id, servicioId, limpio, precio, comision)));
		return id;
	}

	/**
	 * Edición de variante. Si cambia el precio el evento es
	 * {@code PRECIO_CAMBIADO}; si cambia cualquier otro campo,
	 * {@code VARIANTE_EDITADA}. En ambos casos el antes y el después llevan la
	 * variante completa.
	 */
	@Transactional
	public void editarVariante(long id, String nombre, String precioCentavos,
			String comisionCentavos, Usuario actor) {
		exigirAdministrador(actor);
		VarianteServicio actual = exigirVariante(id);

		String limpio = recortar(nombre);
		Map<String, String> errores = new LinkedHashMap<>();
		validarVariante(limpio, precioCentavos, comisionCentavos, errores);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}
		long precio = enteroYaValidado(precioCentavos);
		Long comision = comisionYaValidada(comisionCentavos);
		boolean cambioPrecio = precio != actual.precioCentavos();

		VarianteServicio despues = new VarianteServicio(actual.id(), actual.servicioId(), limpio,
				precio, comision, actual.esGrande(), actual.esExtraGrande(), actual.activo(),
				actual.unidadesTramo());
		repositorio.actualizarVariante(id, limpio, precio, comision);
		auditoria.registrar(ENTIDAD_VARIANTE, String.valueOf(id),
				cambioPrecio ? "PRECIO_CAMBIADO" : "VARIANTE_EDITADA", actor.id(),
				mapa(actual), mapa(despues));
	}

	/** Activación de variante; el servicio solo se vuelve vendible al activarse. */
	@Transactional
	public void activarVariante(long id, Usuario actor) {
		cambiarEstadoVariante(id, true, actor);
	}

	/** Baja lógica de variante: nunca se borra. */
	@Transactional
	public void desactivarVariante(long id, Usuario actor) {
		cambiarEstadoVariante(id, false, actor);
	}

	private void cambiarEstadoVariante(long id, boolean activo, Usuario actor) {
		exigirAdministrador(actor);
		VarianteServicio actual = exigirVariante(id);
		if (actual.activo() == activo) {
			return;
		}
		repositorio.actualizarActivoVariante(id, activo);
		VarianteServicio despues = new VarianteServicio(actual.id(), actual.servicioId(),
				actual.nombre(), actual.precioCentavos(), actual.precioComisionCentavos(),
				actual.esGrande(), actual.esExtraGrande(), activo, actual.unidadesTramo());
		auditoria.registrar(ENTIDAD_VARIANTE, String.valueOf(id), "VARIANTE_EDITADA", actor.id(),
				mapa(actual), mapa(despues));
	}

	// ------------------------------------------------------------ validación

	/** Errores por campo, en español y en el orden del formulario. */
	public Map<String, String> validar(AltaServicio alta) {
		Map<String, String> errores = new LinkedHashMap<>();
		if (alta == null) {
			errores.put("nombre", OBLIGATORIO);
			errores.put("tipo", "Seleccione un tipo de cálculo.");
			errores.put("minimoGramos", OBLIGATORIO);
			errores.put("minimoCentavos", OBLIGATORIO);
			return errores;
		}

		String nombre = recortar(alta.nombre());
		if (nombre.isEmpty()) {
			errores.put("nombre", OBLIGATORIO);
		}
		else if (nombre.length() > LIMITE_NOMBRE) {
			errores.put("nombre", "El nombre no puede exceder " + LIMITE_NOMBRE + " caracteres.");
		}

		TipoCalculo tipo = tipoDe(alta.tipo());
		if (tipo == null) {
			errores.put("tipo", "Seleccione un tipo de cálculo.");
		}
		else if (!tipo.disponible()) {
			errores.put("tipo", tipo.motivoNoDisponible());
		}

		enteroNoNegativo(alta.minimoGramos(), "minimoGramos", errores);
		enteroNoNegativo(alta.minimoCentavos(), "minimoCentavos", errores);

		if (alta.conVariante()) {
			validarVariante(recortar(alta.varianteNombre()), alta.variantePrecio(),
					alta.varianteComision(), errores);
		}
		return errores;
	}

	/** Validación de variante reutilizada por el alta y la edición. */
	private static void validarVariante(String nombre, String precio, String comision,
			Map<String, String> errores) {
		if (nombre == null || nombre.isEmpty()) {
			errores.put("varianteNombre", OBLIGATORIO);
		}
		else if (nombre.length() > LIMITE_NOMBRE_VARIANTE) {
			errores.put("varianteNombre",
					"El nombre no puede exceder " + LIMITE_NOMBRE_VARIANTE + " caracteres.");
		}

		Long precioValido = enteroRango(precio, "variantePrecio", 0, PRECIO_MAXIMO,
				RANGO_PRECIO, errores);
		if (comision != null && !comision.isBlank()) {
			Long comisionValida = enteroRango(comision, "varianteComision", 0, PRECIO_MAXIMO,
					RANGO_COMISION, errores);
			if (comisionValida != null && precioValido != null
					&& comisionValida > precioValido) {
				errores.put("varianteComision", "La comisión no puede superar el precio.");
			}
		}
	}

	private void exigirValida(AltaServicio alta) {
		Map<String, String> errores = validar(alta);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}
	}

	// --------------------------------------------------------------- apoyo

	/**
	 * Código derivado del nombre: mayúsculas, sin acentos ni espacios, cada
	 * carácter no alfanumérico a {@code _}, guiones repetidos colapsados y
	 * extremos limpiados, máximo {@value #LIMITE_CODIGO} caracteres y
	 * {@code SERVICIO} si no queda nada.
	 */
	static String derivarCodigo(String nombre) {
		String sinAcentos = Normalizer.normalize(recortar(nombre), Normalizer.Form.NFD)
			.replaceAll("\\p{M}+", "");
		StringBuilder construido = new StringBuilder(sinAcentos.length());
		for (char caracter : sinAcentos.toUpperCase(Locale.ROOT).toCharArray()) {
			construido.append(Character.isLetterOrDigit(caracter) ? caracter : '_');
		}
		String limpio = construido.toString()
			.replaceAll("_+", "_")
			.replaceAll("^_+|_+$", "");
		if (limpio.length() > LIMITE_CODIGO) {
			limpio = limpio.substring(0, LIMITE_CODIGO).replaceAll("_+$", "");
		}
		return limpio.isEmpty() ? "SERVICIO" : limpio;
	}

	/** El código libre más cercano: base, base_2, base_3… dentro del límite. */
	private CandidatoCodigo codigoDisponible(String nombre) {
		String base = derivarCodigo(nombre);
		CandidatoCodigo candidato = new CandidatoCodigo(base, base, 1);
		return repositorio.existeCodigo(candidato.valor())
				? siguienteCodigoLibre(candidato) : candidato;
	}

	/** El primer candidato <strong>después</strong> de {@code actual} que no esté tomado. */
	private CandidatoCodigo siguienteCodigoLibre(CandidatoCodigo actual) {
		CandidatoCodigo candidato = siguienteSufijo(actual);
		while (repositorio.existeCodigo(candidato.valor())) {
			candidato = siguienteSufijo(candidato);
		}
		return candidato;
	}

	private static CandidatoCodigo siguienteSufijo(CandidatoCodigo actual) {
		int sufijo = actual.sufijo() + 1;
		if (sufijo > 999) {
			throw new ConflictoException(
					"No se pudo derivar un código único para ese servicio.");
		}
		return new CandidatoCodigo(actual.base(), sufijado(actual.base(), sufijo), sufijo);
	}

	/** {@code base}, {@code base_2}… recortada para caber en el límite. */
	private static String sufijado(String base, int sufijo) {
		String textoSufijo = "_" + sufijo;
		String recortado = base.length() + textoSufijo.length() > LIMITE_CODIGO
				? base.substring(0, LIMITE_CODIGO - textoSufijo.length()).replaceAll("_+$", "")
				: base;
		return recortado + textoSufijo;
	}

	/** Un candidato de código: la base derivada, su valor actual y su sufijo. */
	private record CandidatoCodigo(String base, String valor, int sufijo) {
	}

	/** El motivo de activación como frase: mayúscula inicial y punto final. */
	private static String frase(String motivo) {
		return Character.toUpperCase(motivo.charAt(0)) + motivo.substring(1) + ".";
	}

	private static TipoCalculo tipoDe(String valor) {
		String limpio = recortar(valor);
		if (limpio.isEmpty()) {
			return null;
		}
		for (TipoCalculo tipo : TipoCalculo.values()) {
			if (tipo.name().equals(limpio)) {
				return tipo;
			}
		}
		return null;
	}

	private static Long enteroNoNegativo(String valor, String campo,
			Map<String, String> errores) {
		return enteroRango(valor, campo, 0, Long.MAX_VALUE,
				"Debe ser mayor o igual a 0.", errores);
	}

	private static Long enteroRango(String valor, String campo, long minimo, long maximo,
			String mensajeDeRango, Map<String, String> errores) {
		if (valor == null || valor.isBlank()) {
			errores.put(campo, OBLIGATORIO);
			return null;
		}
		long numero;
		try {
			numero = Long.parseLong(valor.trim());
		}
		catch (NumberFormatException e) {
			errores.put(campo, NO_NUMERICO);
			return null;
		}
		if (numero < minimo || numero > maximo) {
			errores.put(campo, mensajeDeRango);
			return null;
		}
		return numero;
	}

	/** La validación anterior ya garantiza texto numérico dentro de rango. */
	private static long enteroYaValidado(String valor) {
		return Long.parseLong(valor.trim());
	}

	private static Long comisionYaValidada(String valor) {
		if (valor == null || valor.isBlank()) {
			return null;
		}
		return Long.parseLong(valor.trim());
	}

	private Servicio exigirServicio(long id) {
		return repositorio.porId(id)
			.orElseThrow(() -> new NoEncontradoException("Servicio no encontrado."));
	}

	private VarianteServicio exigirVariante(long id) {
		return repositorio.variantePorId(id)
			.orElseThrow(() -> new NoEncontradoException("Variante no encontrada."));
	}

	private static void exigirAdministrador(Usuario actor) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccessDeniedException("Solo el administrador puede modificar el catálogo.");
		}
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	private static Map<String, Object> mapa(Servicio servicio) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("codigo", servicio.codigo());
		datos.put("nombre", servicio.nombre());
		datos.put("tipo", servicio.tipo().name());
		datos.put("minimo_gramos", servicio.minimoGramos());
		datos.put("minimo_centavos", servicio.minimoCentavos());
		datos.put("requiere_autorizacion", servicio.requiereAutorizacion());
		datos.put("activo", servicio.activo());
		return datos;
	}

	private static Map<String, Object> mapa(VarianteServicio variante) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("nombre", variante.nombre());
		datos.put("precio_centavos", variante.precioCentavos());
		datos.put("precio_comision_centavos", variante.precioComisionCentavos());
		datos.put("activo", variante.activo());
		datos.put("unidades_tramo", variante.unidadesTramo());
		return datos;
	}

	private static Servicio servicioCreado(long id, String codigo, String nombre,
			TipoCalculo tipo, long minimoGramos, long minimoCentavos,
			boolean requiereAutorizacion) {
		return new Servicio(id, codigo, nombre, tipo, minimoGramos, minimoCentavos,
				requiereAutorizacion, false, true, 0, List.of());
	}

	private static VarianteServicio varianteCreada(long id, long servicioId, String nombre,
			long precio, Long comision) {
		return new VarianteServicio(id, servicioId, nombre, precio, comision, false, false, true);
	}

	private static Servicio conActivo(Servicio servicio, boolean activo) {
		return new Servicio(servicio.id(), servicio.codigo(), servicio.nombre(), servicio.tipo(),
				servicio.minimoGramos(), servicio.minimoCentavos(),
				servicio.requiereAutorizacion(), servicio.permitePromocion(), activo,
				servicio.orden(), servicio.variantes(), servicio.tramos());
	}

}
