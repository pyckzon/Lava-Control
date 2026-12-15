package com.lavacontrol.negocio;

import com.lavacontrol.audit.AuditoriaService;
import com.lavacontrol.shared.LavaBusinessProperties;
import com.lavacontrol.shared.Reloj;
import com.lavacontrol.shared.Telefono;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Identidad del negocio (ADR-045 y ADR-058): hasta la configuración inicial no hay
 * fila, y mientras tanto {@link #efectivo()} devuelve los valores por defecto
 * de {@link LavaBusinessProperties} para que el acceso y el panel siempre
 * tengan algo que mostrar. Ninguna pantalla debe leer las properties
 * directamente: los datos capturados viven solo en la tabla {@code negocio}.
 *
 * <p>El teléfono es obligatorio y, como el del cliente (ADR-058), debe ser
 * <strong>exactamente10 dígitos</strong> {@code [0-9]{10}} sin espacios ni
 * símbolos, validado tal cual viene.</p>
 */
@Service
public class NegocioService {

	static final String ENTIDAD = "NEGOCIO";
	static final String ID_UNICA = "1";

	private static final int LIMITE_NOMBRE = 80;
	private static final int LIMITE_DIRECCION = 120;
	private static final int LIMITE_LEMA = 120;

	private static final String OBLIGATORIO = "Este campo es obligatorio.";

	private final NegocioRepository repositorio;
	private final LavaBusinessProperties respaldo;
	private final AuditoriaService auditoria;
	private final Reloj reloj;

	public NegocioService(NegocioRepository repositorio, LavaBusinessProperties respaldo,
			AuditoriaService auditoria, Reloj reloj) {
		this.repositorio = Objects.requireNonNull(repositorio, "el repositorio no puede ser nulo");
		this.respaldo = Objects.requireNonNull(respaldo, "el respaldo no puede ser nulo");
		this.auditoria = Objects.requireNonNull(auditoria, "el servicio de auditoría no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
	}

	/** La fila capturada en el setup; vacía si aún no se capturó. */
	public Optional<DatosNegocio> actual() {
		return repositorio.actual();
	}

	/**
	 * Los datos a mostrar en cualquier pantalla: los de la base si existen y,
	 * si no, los valores por defecto de configuración. Nunca devuelve nulos.
	 */
	public DatosNegocio efectivo() {
		return repositorio.actual()
			.map(DatosNegocio::recortados)
			.orElseGet(this::respaldoPorDefecto);
	}

	/**
	 * Alta de la fila única, usada por la configuración inicial. No audita:
	 * el setup queda auditado con {@code SETUP_ADMIN}.
	 */
	@Transactional
	public void guardarInicial(DatosNegocio datos, long actorId) {
		repositorio.guardar(exigirValidos(datos), reloj.ahora());
	}

	/**
	 * Edición posterior desde {@code /negocio}: audita
	 * {@code NEGOCIO_EDITADO} con el antes y el después en JSON canónico.
	 */
	@Transactional
	public void actualizar(DatosNegocio datos, long actorId) {
		DatosNegocio limpio = exigirValidos(datos);
		DatosNegocio antes = repositorio.actual().orElse(null);
		repositorio.guardar(limpio, reloj.ahora());
		auditoria.registrar(ENTIDAD, ID_UNICA, "NEGOCIO_EDITADO", actorId,
				antes == null ? null : mapa(antes), mapa(limpio));
	}

	/**
	 * Errores por campo, en español y en el orden del formulario, para
	 * pintarlos junto a los de credenciales en el mismo formulario.
	 * Las claves son {@code nombreNegocio}, {@code direccion}, {@code telefono}
	 * y {@code lema}.
	 */
	public Map<String, String> validar(DatosNegocio datos) {
		Map<String, String> errores = new LinkedHashMap<>();
		if (datos == null) {
			errores.put("nombreNegocio", OBLIGATORIO);
			errores.put("direccion", OBLIGATORIO);
			errores.put("telefono", OBLIGATORIO);
			return errores;
		}

		String nombre = recortar(datos.nombre());
		String direccion = recortar(datos.direccion());
		// ADR-058: el teléfono se valida tal cual viene, sin recortar
		// espacios; un valor solo de espacios sigue siendo obligatorio.
		String telefono = datos.telefono() == null ? "" : datos.telefono();
		String lema = recortar(datos.lema());

		if (nombre.isEmpty()) {
			errores.put("nombreNegocio", OBLIGATORIO);
		}
		else if (nombre.length() > LIMITE_NOMBRE) {
			errores.put("nombreNegocio",
					"El nombre del negocio no puede exceder " + LIMITE_NOMBRE + " caracteres.");
		}

		if (direccion.isEmpty()) {
			errores.put("direccion", OBLIGATORIO);
		}
		else if (direccion.length() > LIMITE_DIRECCION) {
			errores.put("direccion",
					"La dirección no puede exceder " + LIMITE_DIRECCION + " caracteres.");
		}

		if (telefono.isBlank()) {
			errores.put("telefono", OBLIGATORIO);
		}
		else if (!Telefono.exactosDiez(telefono)) {
			// ADR-058: se valida tal cual viene, sin quitar espacios ni
			// símbolos en silencio; el error va junto al campo.
			errores.put("telefono", Telefono.MENSAJE);
		}

		if (lema.length() > LIMITE_LEMA) {
			errores.put("lema",
					"El lema no puede exceder " + LIMITE_LEMA + " caracteres.");
		}
		return errores;
	}

	private DatosNegocio exigirValidos(DatosNegocio datos) {
		Map<String, String> errores = validar(datos);
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}
		return datos.recortados();
	}

	private DatosNegocio respaldoPorDefecto() {
		return new DatosNegocio(texto(respaldo.nombre(), "Lava-Control"),
				texto(respaldo.direccion(), ""), texto(respaldo.telefono(), ""),
				texto(respaldo.lema(), "")).recortados();
	}

	private static String texto(String valor, String porDefecto) {
		if (valor == null || valor.isBlank()) {
			return porDefecto;
		}
		return valor;
	}

	private static String recortar(String valor) {
		return valor == null ? "" : valor.trim();
	}

	private static Map<String, String> mapa(DatosNegocio datos) {
		DatosNegocio limpio = datos.recortados();
		return Map.of("nombre", limpio.nombre(), "direccion", limpio.direccion(),
				"telefono", limpio.telefono(), "lema", limpio.lema());
	}

}
