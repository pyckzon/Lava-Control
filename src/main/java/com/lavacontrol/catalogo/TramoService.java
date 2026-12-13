package com.lavacontrol.catalogo;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Guardado de la tabla de tramos de un servicio (ADR-049, spec §5.6). La tabla
 * completa se valida y se escribe en <strong>una sola transacción</strong>: si
 * algo no cierra (hueco, solape, precio en cero, menos de 12 tramos) no se
 * escribe nada, ni siquiera a medias. Solo el administrador, con el rol
 * revalidado dentro del servicio y un único evento de auditoría con el antes y
 * el después.
 *
 * <p>No se exige monotonía: 10 = 12000 y 11 = 13500 es válido (docena).</p>
 */
@Service
public class TramoService {

	static final String ENTIDAD_SERVICIO = "SERVICIO";
	static final String ACCION_TRAMOS = "SERVICIO_TRAMOS_ACTUALIZADOS";

	/** La tabla de la spec §5.6: exactamente los tramos 1 a 12. */
	public static final int TOTAL_TRAMOS = Tramo.MAX_UNIDADES;

	/** Clave de error de la tabla completa (va al resumen y a la tarjeta). */
	static final String CLAVE_TABLA = "tramos";

	private static final String OBLIGATORIO = "Este campo es obligatorio.";
	private static final String NO_NUMERICO = "Debe ser un número entero.";
	private static final String SIN_MONTO = "El precio debe ser mayor que cero.";
	/**
	 * La tabla no cierra. Es público porque la capa web lo reexpresa en pesos
	 * al pintarlo: una sola frase en todo el sistema (revisión L2).
	 */
	public static final String TABLA_INCOMPLETA =
			"La tabla debe tener exactamente los 12 tramos, del 1 al 12, seguidos "
					+ "y sin huecos ni solapes.";

	private final TramoRepository tramos;
	private final CatalogoRepository catalogo;
	private final AuditoriaService auditoria;

	public TramoService(TramoRepository tramos, CatalogoRepository catalogo,
			AuditoriaService auditoria) {
		this.tramos = Objects.requireNonNull(tramos, "el repositorio de tramos no puede ser nulo");
		this.catalogo = Objects.requireNonNull(catalogo, "el repositorio del catálogo no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
	}

	/**
	 * Valida y guarda la tabla completa de tramos de un servicio.
	 *
	 * @param servicioId servicio dueño de la tabla
	 * @param precios    los 12 precios en centavos, en orden de la tabla
	 *                   (índice 0 = tramo de 1 unidad); texto porque los valida
	 *                   aquí el mismo servidor que los guarda
	 * @param actor      usuario que hace el cambio, debe ser administrador
	 * @throws ValidacionException   si la tabla no está completa o un precio no
	 *                               es válido; no se escribe nada
	 * @throws NoEncontradoException si el servicio no existe
	 * @throws AccessDeniedException si el actor no es administrador
	 */
	@Transactional
	public void guardar(long servicioId, List<String> precios, Usuario actor) {
		exigirAdministrador(actor);
		exigirServicio(servicioId);

		if (precios == null || precios.size() != TOTAL_TRAMOS) {
			throw new ValidacionException(Map.of(CLAVE_TABLA, TABLA_INCOMPLETA));
		}

		Map<String, String> errores = new LinkedHashMap<>();
		long[] montos = new long[TOTAL_TRAMOS];
		for (int i = 0; i < TOTAL_TRAMOS; i++) {
			Long monto = precioDe(precios.get(i), clave(i), errores);
			if (monto != null) {
				montos[i] = monto;
			}
		}
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}

		List<Tramo> antes = tramos.listarPorServicio(servicioId);
		List<Tramo> propuesta = proponer(servicioId, montos, antes);

		escribir(propuesta, antes);

		// Se valida lo que quedó <strong>persistido</strong>, no la propuesta
		// idealizada: así una fila vieja con rango multi-unidad, un hueco o un
		// solape se detecta de verdad y la transacción hace rollback completo.
		List<Tramo> despues = tramos.listarPorServicio(servicioId);
		Map<String, String> estructura = validarTabla(tablaVigente(despues));
		if (!estructura.isEmpty()) {
			throw new ValidacionException(estructura);
		}

		auditoria.registrar(ENTIDAD_SERVICIO, String.valueOf(servicioId), ACCION_TRAMOS,
				actor.id(), mapa(antes), mapa(despues));
	}

	/** Solo los tramos vigentes (activos); los de baja no cuentan para la tabla. */
	private static List<Tramo> tablaVigente(List<Tramo> tramos) {
		return tramos.stream().filter(Tramo::activo).toList();
	}

	/**
	 * Reglas de la tabla completa (spec §7.1): 12 tramos que cubren exactamente
	 * las unidades 1 a 12, sin huecos ni solapes, con precio mayor que cero.
	 * <strong>No</strong> se exige monotonía. Se devuelve un error por campo o
	 * {@code tramos} para la tabla; vacío si la tabla es válida.
	 */
	static Map<String, String> validarTabla(List<Tramo> tabla) {
		Map<String, String> errores = new LinkedHashMap<>();
		if (tabla == null || tabla.size() != TOTAL_TRAMOS) {
			errores.put(CLAVE_TABLA, TABLA_INCOMPLETA);
			return errores;
		}

		boolean[] cubierto = new boolean[TOTAL_TRAMOS + 1];
		for (int i = 0; i < tabla.size(); i++) {
			Tramo tramo = tabla.get(i);
			if (tramo == null) {
				errores.put(CLAVE_TABLA, TABLA_INCOMPLETA);
				continue;
			}
			if (tramo.precioTotalCentavos() <= 0) {
				errores.put(clave(i), SIN_MONTO);
			}
			if (tramo.desde() < 1 || tramo.hasta() > TOTAL_TRAMOS
					|| tramo.desde() > tramo.hasta()) {
				errores.put(CLAVE_TABLA, TABLA_INCOMPLETA);
				continue;
			}
			for (int unidades = tramo.desde(); unidades <= tramo.hasta(); unidades++) {
				if (cubierto[unidades]) {
					errores.put(CLAVE_TABLA, TABLA_INCOMPLETA);
				}
				cubierto[unidades] = true;
			}
		}
		for (int unidades = 1; unidades <= TOTAL_TRAMOS; unidades++) {
			if (!cubierto[unidades]) {
				errores.put(CLAVE_TABLA, TABLA_INCOMPLETA);
			}
		}
		return errores;
	}

	/** La tabla propuesta: 12 filas de 1 unidad, con el id de la que reemplaza. */
	private static List<Tramo> proponer(long servicioId, long[] montos, List<Tramo> actuales) {
		Map<Integer, Tramo> existentes = new HashMap<>();
		for (Tramo tramo : actuales) {
			existentes.put(tramo.desde(), tramo);
		}
		List<Tramo> propuesta = new ArrayList<>(TOTAL_TRAMOS);
		for (int i = 0; i < TOTAL_TRAMOS; i++) {
			Tramo existente = existentes.get(i + 1);
			propuesta.add(new Tramo(existente == null ? 0 : existente.id(), servicioId,
					i + 1, i + 1, montos[i], true, i + 1));
		}
		return propuesta;
	}

	/**
	 * Escribe la tabla validada: lo que cambia se actualiza —precio, rango,
	 * orden y estado, para normalizar filas viejas—, lo que falta se inserta y
	 * lo que quede fuera del rango 1 a 12 se desactiva (nada se borra). Como la
	 * validación final corre sobre lo persistido y dentro de la misma
	 * transacción, una tabla que no cierra no deja nada escrito.
	 */
	private void escribir(List<Tramo> propuesta, List<Tramo> actuales) {
		Map<Integer, Tramo> existentes = new HashMap<>();
		for (Tramo tramo : actuales) {
			existentes.put(tramo.desde(), tramo);
		}
		for (Tramo nuevo : propuesta) {
			Tramo existente = existentes.get(nuevo.desde());
			if (existente == null) {
				tramos.insertar(nuevo.servicioId(), nuevo.desde(), nuevo.hasta(),
						nuevo.precioTotalCentavos(), nuevo.orden());
			}
			else if (existente.precioTotalCentavos() != nuevo.precioTotalCentavos()
					|| existente.desde() != nuevo.desde()
					|| existente.hasta() != nuevo.hasta()
					|| existente.orden() != nuevo.orden()
					|| !existente.activo()) {
				tramos.actualizar(existente.id(), nuevo.desde(), nuevo.hasta(),
						nuevo.precioTotalCentavos(), nuevo.orden());
			}
		}
		for (Tramo tramo : actuales) {
			if (tramo.activo() && (tramo.desde() < 1 || tramo.desde() > TOTAL_TRAMOS)) {
				tramos.desactivar(tramo.id());
			}
		}
	}

	/** Precio capturado: obligatorio, entero y mayor que cero. */
	private static Long precioDe(String texto, String clave, Map<String, String> errores) {
		if (texto == null || texto.isBlank()) {
			errores.put(clave, OBLIGATORIO);
			return null;
		}
		long numero;
		try {
			numero = Long.parseLong(texto.trim());
		}
		catch (NumberFormatException e) {
			errores.put(clave, NO_NUMERICO);
			return null;
		}
		if (numero <= 0) {
			errores.put(clave, SIN_MONTO);
			return null;
		}
		return numero;
	}

	/** Clave de error de una fila de la tabla: coincide con el nombre del campo. */
	static String clave(int indice) {
		return "precios[" + indice + "]";
	}

	/** Snapshot de la tabla para la auditoría, en JSON canónico. */
	private static Map<String, Object> mapa(List<Tramo> tramos) {
		List<Map<String, Object>> filas = new ArrayList<>(tramos.size());
		for (Tramo tramo : tramos) {
			Map<String, Object> fila = new LinkedHashMap<>();
			fila.put("desde", tramo.desde());
			fila.put("hasta", tramo.hasta());
			fila.put("precio_total_centavos", tramo.precioTotalCentavos());
			fila.put("activo", tramo.activo());
			filas.add(fila);
		}
		return Map.of("tramos", filas);
	}

	private Servicio exigirServicio(long id) {
		return catalogo.porId(id)
			.orElseThrow(() -> new NoEncontradoException("Servicio no encontrado."));
	}

	private static void exigirAdministrador(Usuario actor) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccessDeniedException("Solo el administrador puede modificar los tramos.");
		}
	}

}
