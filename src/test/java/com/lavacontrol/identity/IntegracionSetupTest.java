package com.lavacontrol.identity;

import com.lavacontrol.pruebas.BaseDeDatosPrueba;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spec §6: el alta del primer administrador es atómica. Sobre un archivo
 * SQLite real (nunca {@code :memory:}) se lanzan dos intentos simultáneos y
 * solo uno puede ganar.
 *
 * <p>Los métodos están ordenados: la prueba de concurrencia parte de una
 * base vacía y es la única que crea usuarios.</p>
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IntegracionSetupTest {

	@TempDir
	static Path directorio;

	@DynamicPropertySource
	static void baseDeDatos(DynamicPropertyRegistry registro) {
		BaseDeDatosPrueba.registrar(registro, directorio);
	}

	@Autowired
	private UsuarioService servicio;

	@Autowired
	private UsuarioRepository repositorio;

	@Test
	@Order(1)
	void dosIntentosSimultaneosSoloUnoGanaYElOtroRecibeConflicto() throws Exception {
		assertThat(repositorio.contarTodos()).isZero();

		int cantidadDeIntentos = 2;
		ExecutorService pool = Executors.newFixedThreadPool(cantidadDeIntentos);
		CyclicBarrier barrera = new CyclicBarrier(cantidadDeIntentos);
		List<Callable<Object>> intentos = java.util.stream.IntStream
			.range(0, cantidadDeIntentos)
			.mapToObj(i -> (Callable<Object>) () -> {
				barrera.await(10, TimeUnit.SECONDS);
				try {
					return servicio.crearPrimerAdmin("admin" + i, "clave-segura-12",
							"clave-segura-12", "Administrador " + i);
				}
				catch (com.lavacontrol.shared.ConflictoException e) {
					return e;
				}
			})
			.toList();

		try {
			List<Future<Object>> futuros = pool.invokeAll(intentos, 30, TimeUnit.SECONDS);
			long ganadores = 0;
			long perdedores = 0;
			for (Future<Object> futuro : futuros) {
				Object resultado = futuro.get(30, TimeUnit.SECONDS);
				if (resultado instanceof Long) {
					ganadores++;
				}
				else if (resultado instanceof com.lavacontrol.shared.ConflictoException) {
					perdedores++;
				}
				else {
					throw new AssertionError("resultado inesperado: " + resultado);
				}
			}

			assertThat(ganadores).isEqualTo(1);
			assertThat(perdedores).isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}

		assertThat(repositorio.contarTodos()).isEqualTo(1);
	}

	@Test
	@Order(2)
	void unTercerIntentoDeSetupTambienRecibeConflicto() {
		assertThatThrownBy(
				() -> servicio.crearPrimerAdmin("otro", "clave-segura-12", "clave-segura-12",
						"Otro"))
			.isInstanceOf(com.lavacontrol.shared.ConflictoException.class);

		assertThat(repositorio.contarTodos()).isEqualTo(1);
	}

}
