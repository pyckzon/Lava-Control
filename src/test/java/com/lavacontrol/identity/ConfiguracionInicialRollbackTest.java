package com.lavacontrol.identity;

import com.lavacontrol.audit.AuditoriaRepository;
import com.lavacontrol.negocio.DatosNegocio;
import com.lavacontrol.negocio.NegocioRepository;
import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Rollback real de la configuración inicial (ADR-045): si el alta del
 * negocio falla <strong>dentro</strong> de la transacción, el administrador y
 * su evento {@code SETUP_ADMIN} también se revocan. El repositorio de
 * negocio se sustituye por un doble que falla al guardar, para forzar el
 * fallo en el segundo paso de la transacción.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ConfiguracionInicialRollbackTest {

	private static final String CLAVE = "clave-segura-12";

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@MockitoBean
	private NegocioRepository negocios;

	@Autowired
	private ConfiguracionInicialService configuracion;

	@Autowired
	private UsuarioRepository usuarios;

	@Autowired
	private AuditoriaRepository auditoria;

	@BeforeEach
	void preparar() {
		when(negocios.actual()).thenReturn(Optional.empty());
		doThrow(new IllegalStateException("fallo simulado al guardar el negocio"))
			.when(negocios)
			.guardar(any(DatosNegocio.class), any(Instant.class));
	}

	@Test
	void siElNegocioFallaDentroDeLaTransaccionNoQuedaNiElAdministradorNiSuAuditoria() {
		assertThatThrownBy(() -> configuracion.configurar(
				new DatosNegocio("Lava Limpia", "Calle 1 #2", "555 010 2030", ""),
				"duenio", CLAVE, CLAVE, "Dueño"))
			.isInstanceOf(IllegalStateException.class);

		assertThat(usuarios.contarTodos()).isZero();
		assertThat(auditoria.contar("USUARIO", "SETUP_ADMIN", null, null, null)).isZero();
	}

}
