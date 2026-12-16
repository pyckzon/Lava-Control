package com.lavacontrol.audit;

import com.lavacontrol.shared.Reloj;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * Registro y verificación de la cadena de hash de auditoría (spec §13).
 *
 * <pre>
 * payload     = entidad|entidad_id|accion|actor|ocurrido_at|antes|despues
 * hash_actual = SHA-256(hash_anterior + payload) en hexadecimal
 * </pre>
 *
 * Reglas: el primer evento parte de 64 ceros; un {@code actor} nulo se firma
 * como cadena vacía y {@code antes}/{@code despues} nulos como el literal
 * {@code null}. La misma regla se aplica al firmar y al verificar.
 */
@Service
public class AuditoriaService {

	/** hash_anterior del primer evento de la cadena. */
	public static final String GENESIS = "0".repeat(64);

	private static final Logger BITACORA = LoggerFactory.getLogger(AuditoriaService.class);
	private static final String SEPARADOR = "|";

	private final AuditoriaRepository repositorio;
	private final Reloj reloj;

	public AuditoriaService(AuditoriaRepository repositorio, Reloj reloj) {
		this.repositorio = Objects.requireNonNull(repositorio, "el repositorio no puede ser nulo");
		this.reloj = Objects.requireNonNull(reloj, "el reloj no puede ser nulo");
	}

	/**
	 * Calcula el hash encadenado y guarda el evento. Si hay una transacción
	 * abierta, el evento se inserta dentro de ella: si la transacción se
	 * revierte, la auditoría también.
	 *
	 * @param antes  snapshot anterior en JSON canónico, o {@code null}
	 * @param despues snapshot nuevo en JSON canónico, o {@code null}
	 */
	@Transactional
	public EventoAuditoria registrar(String entidad, String entidadId, String accion,
			Long actorId, Map<String, ?> antes, Map<String, ?> despues) {
		Instant ocurrido = reloj.ahora();
		String antesJson = antes == null ? null : JsonCanonico.deMapa(antes);
		String despuesJson = despues == null ? null : JsonCanonico.deMapa(despues);
		String hashAnterior = repositorio.hashUltimo().orElse(GENESIS);
		String hashActual = sha256Hexa(hashAnterior
				+ payload(entidad, entidadId, accion, actorId, ocurrido, antesJson, despuesJson));

		return repositorio.insertar(new NuevoEventoAuditoria(
				entidad, entidadId, accion, actorId, ocurrido,
				antesJson, despuesJson, hashAnterior, hashActual));
	}

	/** Eventos de una entidad+id, de más reciente a más antiguo (historial). */
	public java.util.List<AuditoriaFila> porEntidadYId(String entidad, String entidadId,
			int limite) {
		return repositorio.porEntidadYId(entidad, entidadId, limite);
	}

	/** Búsqueda de la pantalla de auditoría (delegación de lectura). */
	public java.util.List<AuditoriaFila> buscar(String entidad, String accion, String actor,
			Instant desde, Instant hasta, int limite, int offset) {
		return repositorio.buscar(entidad, accion, actor, desde, hasta, limite, offset);
	}

	/**
	 * Recorre toda la cadena y devuelve el id del primer evento roto; vacío si
	 * la cadena está íntegra. Un evento se considera roto si su
	 * {@code hash_anterior} no encadena con el anterior o si su
	 * {@code hash_actual} no corresponde a su contenido.
	 */
	public OptionalLong verificarCadena() {
		List<EventoAuditoria> eventos = repositorio.todasPorOrdenDeId();
		String esperado = GENESIS;
		for (EventoAuditoria evento : eventos) {
			String calculado = sha256Hexa(evento.hashAnterior()
					+ payload(evento.entidad(), evento.entidadId(), evento.accion(),
							evento.actorId(), evento.ocurridoAt(),
							evento.antes(), evento.despues()));
			if (!evento.hashAnterior().equals(esperado) || !calculado.equals(evento.hashActual())) {
				BITACORA.warn("Cadena de auditoría rota en el evento id={}", evento.id());
				return OptionalLong.of(evento.id());
			}
			esperado = evento.hashActual();
		}
		return OptionalLong.empty();
	}

	/** Payload exacto usado para firmar y verificar. */
	static String payload(String entidad, String entidadId, String accion, Long actorId,
			Instant ocurridoAt, String antes, String despues) {
		return String.join(SEPARADOR,
				entidad,
				entidadId,
				accion,
				actorId == null ? "" : String.valueOf(actorId),
				String.valueOf(ocurridoAt.toEpochMilli()),
				antes == null ? "null" : antes,
				despues == null ? "null" : despues);
	}

	/** SHA-256 en hexadecimal minúsculas. */
	static String sha256Hexa(String texto) {
		try {
			byte[] resumen = MessageDigest.getInstance("SHA-256")
				.digest(texto.getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder(resumen.length * 2);
			for (byte b : resumen) {
				hex.append(Character.forDigit((b >> 4) & 0xF, 16));
				hex.append(Character.forDigit(b & 0xF, 16));
			}
			return hex.toString();
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 no disponible", e);
		}
	}

}
