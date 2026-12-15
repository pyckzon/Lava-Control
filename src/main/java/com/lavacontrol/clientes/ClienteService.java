package com.lavacontrol.clientes;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.identity.Rol;
import com.lavacontrol.identity.Usuario;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.Telefono;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reglas de los clientes (ADR-047, ADR-058, spec §5.5).
 *
 * <ul>
 *   <li>Operador y Administrador crean y editan; Soporte no los ve.</li>
 *   <li>El alta se puede hacer en línea desde la captura de la orden y se
 *       guarda en su propia transacción: si después no se guarda la orden, el
 *       cliente permanece. Un cliente sin órdenes es inofensivo; perder la
 *       captura en el mostrador, no.</li>
 *   <li><strong>Teléfono opcional y exacto (ADR-058):</strong> solo el nombre
 *       es obligatorio; el teléfono y la dirección pueden venir vacíos. Si el
 *       teléfono viene, son exactamente10 dígitos sin espacios ni símbolos y
 *       <strong>sin autocorrección</strong>. Vacío = sin teléfono y sin
 *       chequeo de duplicado.</li>
 *   <li>Si el teléfono ya existe se avisa con las coincidencias y se exige
 *       confirmación; no se bloquea, porque una casa comparte número.</li>
 *   <li>Nada se borra: desactivar es solo del administrador y queda auditado.</li>
 * </ul>
 */
@Service
public class ClienteService {

	static final String ENTIDAD = "CLIENTE";

	static final int LIMITE_NOMBRE = 80;
	static final int LIMITE_DIRECCION = 120;
	static final int LIMITE_NOTAS = 300;
	static final int LIMITE_RESULTADOS = 20;
	static final int LIMITE_LISTA = 50;

	private static final String OBLIGATORIO = "Este campo es obligatorio.";

	private final ClienteRepository repositorio;
	private final AuditoriaService auditoria;
	private final Reloj reloj;

	public ClienteService(ClienteRepository repositorio, AuditoriaService auditoria, Reloj reloj) {
		this.repositorio = Objects.requireNonNull(repositorio, "el repositorio no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
	}

	// ------------------------------------------------------------- lecturas

	/** Los primeros clientes activos por nombre, para la pantalla sin búsqueda. */
	public List<Cliente> listar() {
		return repositorio.todos(LIMITE_LISTA);
	}

	/**
	 * Búsqueda del mostrador: por nombre (sin acentos ni mayúsculas) o por los
	 * dígitos del teléfono. Vacía devuelve la lista corta.
	 */
	public List<Cliente> buscar(String consulta) {
		String limpia = recortar(consulta);
		if (limpia.isEmpty()) {
			return listar();
		}
		return repositorio.buscar(normalizarNombre(limpia), soloDigitos(limpia),
				LIMITE_RESULTADOS);
	}

	public Cliente porId(long id) {
		return repositorio.porId(id)
			.orElseThrow(() -> new NoEncontradoException("Cliente no encontrado."));
	}

	/** Coincidencias activas por teléfono, para pintar el aviso de duplicado. */
	public List<Cliente> coincidencias(String telefono) {
		String normalizado = soloDigitos(telefono);
		return normalizado.isEmpty() ? List.of()
				: repositorio.activosPorTelefono(normalizado);
	}

	// ----------------------------------------------------------- escrituras

	/**
	 * Alta. Con {@code confirmar = false} y un teléfono ya usado lanza
	 * {@link TelefonoDuplicadoException} con las coincidencias; con
	 * {@code confirmar = true} crea igual.
	 *
	 * @return el id del cliente creado
	 */
	@Transactional
	public long crear(String nombre, String telefono, String direccion, String notas,
			boolean confirmar, Usuario actor) {
		exigirGestion(actor);
		Map<String, String> errores = validar(nombre, telefono, direccion, notas);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}

		String nombreLimpio = recortar(nombre);
		String telefonoLimpio = recortar(telefono);
		String telefonoNormalizado = soloDigitos(telefonoLimpio);

		// Sin teléfono no hay duplicado que consultar (ADR-058).
		List<Cliente> coincidencias = telefonoNormalizado.isEmpty() ? List.of()
				: repositorio.activosPorTelefono(telefonoNormalizado);
		if (!coincidencias.isEmpty() && !confirmar) {
			throw new TelefonoDuplicadoException(coincidencias);
		}

		long ahora = reloj.ahora().toEpochMilli();
		long id = repositorio.insertar(nombreLimpio, normalizarNombre(nombreLimpio),
				telefonoLimpio, telefonoNormalizado, recortar(direccion), recortar(notas), ahora);

		auditoria.registrar(ENTIDAD, String.valueOf(id), "CLIENTE_CREADO", actor.id(), null,
				mapa(new Cliente(id, nombreLimpio, telefonoLimpio, telefonoNormalizado,
						normalizarNombre(nombreLimpio), recortar(direccion), recortar(notas),
						false, true)));
		return id;
	}

	/**
	 * Edición con antes/después auditado. Operador y administrador.
	 *
	 * <p>Si el teléfono normalizado <strong>cambia</strong> respecto del que ya
	 * tenía el cliente, se consultan los duplicados excluyendo al propio
	 * cliente: con {@code confirmar = false} y coincidencias se lanza
	 * {@link TelefonoDuplicadoException}. Si el teléfono no cambia, no se
	 * consulta nada.</p>
	 */
	@Transactional
	public void editar(long id, String nombre, String telefono, String direccion, String notas,
			boolean confirmar, Usuario actor) {
		exigirGestion(actor);
		Cliente actual = porId(id);
		Map<String, String> errores = validar(nombre, telefono, direccion, notas);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}

		String nombreLimpio = recortar(nombre);
		String telefonoLimpio = recortar(telefono);
		String telefonoNormalizado = soloDigitos(telefonoLimpio);

		// Cambiar el teléfono —incluso vaciarlo— solo consulta duplicados
		// cuando el nuevo viene informado (ADR-058: vacío = sin teléfono).
		if (!telefonoNormalizado.isEmpty()
				&& !telefonoNormalizado.equals(actual.telefonoNormalizado())) {
			List<Cliente> coincidencias = repositorio
				.activosPorTelefono(telefonoNormalizado)
				.stream()
				.filter(coincidencia -> coincidencia.id() != id)
				.toList();
			if (!coincidencias.isEmpty() && !confirmar) {
				throw new TelefonoDuplicadoException(coincidencias);
			}
		}

		Cliente despues = new Cliente(actual.id(), nombreLimpio, telefonoLimpio,
				telefonoNormalizado, normalizarNombre(nombreLimpio), recortar(direccion),
				recortar(notas), actual.frecuente(), actual.activo());

		repositorio.actualizar(id, nombreLimpio, despues.nombreNormalizado(), telefonoLimpio,
				telefonoNormalizado, despues.direccion(), despues.notas(),
				reloj.ahora().toEpochMilli());
		auditoria.registrar(ENTIDAD, String.valueOf(id), "CLIENTE_EDITADO", actor.id(),
				mapa(actual), mapa(despues));
	}

	/**
	 * Baja lógica: solo el administrador. El cliente sale de la búsqueda y sus
	 * órdenes lo siguen mostrando.
	 */
	@Transactional
	public void desactivar(long id, Usuario actor) {
		exigirAdministrador(actor);
		Cliente actual = porId(id);
		if (!actual.activo()) {
			return;
		}
		repositorio.actualizarActivo(id, false, reloj.ahora().toEpochMilli());
		auditoria.registrar(ENTIDAD, String.valueOf(id), "CLIENTE_DESACTIVADO", actor.id(),
				mapa(actual), mapa(new Cliente(actual.id(), actual.nombre(), actual.telefono(),
						actual.telefonoNormalizado(), actual.nombreNormalizado(),
						actual.direccion(), actual.notas(), actual.frecuente(), false)));
	}

	// ------------------------------------------------------------ validación

	/** Errores por campo, en español y en el orden del formulario. */
	public Map<String, String> validar(String nombre, String telefono, String direccion,
			String notas) {
		Map<String, String> errores = new LinkedHashMap<>();
		String nombreLimpio = recortar(nombre);
		if (nombreLimpio.isEmpty()) {
			errores.put("nombre", OBLIGATORIO);
		}
		else if (nombreLimpio.length() > LIMITE_NOMBRE) {
			errores.put("nombre",
					"El nombre no puede exceder " + LIMITE_NOMBRE + " caracteres.");
		}

		String telefonoCapturado = telefono == null ? "" : telefono;
		if (Telefono.informado(telefonoCapturado) && !Telefono.exactosDiez(telefonoCapturado)) {
			// ADR-058: se valida tal cual viene, sin quitar espacios ni
			// símbolos en silencio; el error va junto al campo.
			errores.put("telefono", Telefono.MENSAJE);
		}

		if (recortar(direccion).length() > LIMITE_DIRECCION) {
			errores.put("direccion",
					"La dirección no puede exceder " + LIMITE_DIRECCION + " caracteres.");
		}
		if (recortar(notas).length() > LIMITE_NOTAS) {
			errores.put("notas",
					"Las notas no pueden exceder " + LIMITE_NOTAS + " caracteres.");
		}
		return errores;
	}

	// --------------------------------------------------------------- apoyo

	/**
	 * Nombre comparable: lo que se guarda en {@code nombre_normalizado} (V5).
	 * Delega en {@link NormalizadorNombre} para que la aplicación y el
	 * backfill de {@code V6} calculen siempre lo mismo.
	 */
	public static String normalizarNombre(String valor) {
		return NormalizadorNombre.normalizar(valor);
	}

	/** Teléfono comparable: solo los dígitos, sin espacios ni signos. */
	public static String soloDigitos(String valor) {
		return recortar(valor).replaceAll("\\D", "");
	}

	/**
	 * Lista blanca: solo operador y administrador gestionan clientes. Cualquier
	 * otro rol (hoy Soporte) queda fuera, también los que agregue el futuro.
	 */
	private static void exigirGestion(Usuario actor) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.OPERADOR && actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccessDeniedException(
					"Solo el operador y el administrador pueden gestionar clientes.");
		}
	}

	private static void exigirAdministrador(Usuario actor) {
		Objects.requireNonNull(actor, "el actor no puede ser nulo");
		if (actor.rol() != Rol.ADMINISTRADOR) {
			throw new AccessDeniedException("Solo el administrador puede desactivar un cliente.");
		}
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	private static Map<String, Object> mapa(Cliente cliente) {
		Map<String, Object> datos = new LinkedHashMap<>();
		datos.put("nombre", cliente.nombre());
		datos.put("telefono", cliente.telefono());
		datos.put("direccion", cliente.direccion());
		datos.put("notas", cliente.notas());
		datos.put("activo", cliente.activo());
		return datos;
	}

}
