package com.lavacontrol.identity;

import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioService;
import com.lavacontrol.shared.NoEncontradoException;
import com.lavacontrol.shared.ValidacionException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Configuración inicial de la instancia, una sola vez (spec §6 y §14,
 * ADR-045): captura la identidad del negocio y crea el primer administrador
 * de forma atómica. Si algo falla, no queda ni el negocio ni el usuario.
 *
 * <p>El flujo está ordenado a propósito:</p>
 *
 * <ol>
 *   <li>Exige cero usuarios (si ya hay, responde 404).</li>
 *   <li>Valida <strong>ambos</strong> bloques juntos, acumulando los errores
 *       de negocio y de credenciales en un solo {@link ValidacionException}
 *       para pintarlos todos en el mismo formulario.</li>
 *   <li>Codifica la contraseña (BCrypt, lo más lento) <strong>sin</strong>
 *       transacción abierta: así la otra petición de la carrera puede
 *       consultar la tabla y recibe 409 en lugar de bloquearse contra la
 *       única conexión del pool.</li>
 *   <li>Escribe usuario y negocio en una única transacción.</li>
 * </ol>
 */
@Service
public class ConfiguracionInicialService {

	private final UsuarioService usuarios;
	private final UsuarioRepository usuariosRepositorio;
	private final NegocioService negocio;
	private final PasswordEncoder codificador;
	private final TransactionTemplate transaccion;

	public ConfiguracionInicialService(UsuarioService usuarios, UsuarioRepository usuariosRepositorio,
			NegocioService negocio, PasswordEncoder codificador,
			PlatformTransactionManager gestorDeTransacciones) {
		this.usuarios = Objects.requireNonNull(usuarios, "el servicio de usuarios no puede ser nulo");
		this.usuariosRepositorio = Objects.requireNonNull(usuariosRepositorio,
				"el repositorio de usuarios no puede ser nulo");
		this.negocio = Objects.requireNonNull(negocio, "el servicio de negocio no puede ser nulo");
		this.codificador = Objects.requireNonNull(codificador, "el codificador no puede ser nulo");
		this.transaccion = new TransactionTemplate(Objects.requireNonNull(gestorDeTransacciones,
				"el gestor de transacciones no puede ser nulo"));
	}

	/**
	 * Captura el negocio y crea el primer administrador. Exige cero usuarios,
	 * valida ambos bloques y escribe todo en una transacción.
	 *
	 * @return el id del administrador creado
	 * @throws NoEncontradoException si ya hay usuarios (404)
	 * @throws ValidacionException   con todos los errores de ambos bloques
	 * @throws com.lavacontrol.shared.ConflictoException si otra petición
	 *         ganó la carrera (409)
	 */
	public long configurar(DatosNegocio datos, String username, String password,
			String confirmacion, String nombre) {
		exigirSinUsuarios();

		Map<String, String> errores = new LinkedHashMap<>();
		errores.putAll(negocio.validar(datos));
		// El primer usuario es siempre administrador (ADR-054): mínimo 8.
		errores.putAll(PoliticaCredenciales.validar(username, password, confirmacion, nombre,
				Rol.ADMINISTRADOR));
		if (!errores.isEmpty()) {
			throw new ValidacionException(errores);
		}

		String hash = codificador.encode(password);
		return transaccion.execute(estado -> {
			long adminId = usuarios.crearPrimerAdminCodificado(username, hash, nombre.trim());
			negocio.guardarInicial(datos, adminId);
			return adminId;
		});
	}

	/** Lo usa el {@code GET /setup} para no pintar el formulario si ya hay usuarios. */
	public void exigirSinUsuarios() {
		if (usuariosRepositorio.contarTodos() > 0) {
			throw new NoEncontradoException("La configuración inicial ya se realizó.");
		}
	}

}
