package com.lavacontrol.order;

import com.lavacontrol.shared.ReglaNegocioException;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Calculadora de domicilio pura (plan §5.1.3, ADR-055 y ADR-056): fórmula
 * {@code max(mínimo, ceil_a_peso(km_ida × factor / 8 × $24 × 1.35))} con
 * aritmética entera exacta, redondeo hacia arriba al peso ANTES del mínimo,
 * factor según el modo —4 recoger y entregar,2 solo entrega— y snapshot de
 * modo, km, parámetros y desglose. Sin Spring, sin reloj y sin base.
 */
class CalculadoraDomicilioTest {

	private static final CalculadoraDomicilio.Parametros POR_DEFECTO =
			new CalculadoraDomicilio.Parametros(8, 2400, 35, 3000);

	@Test
	void cincoKilometrosCompletosCobran81Pesos() {
		// 5 km → viaje 20 km / 8 = 2.5 L × $24 = $60 × 1.35 = $81.00 exacto.
		CalculadoraDomicilio.Resultado r = CalculadoraDomicilio.calcular(5000,
				ModoDomicilio.COMPLETO, POR_DEFECTO);

		assertThat(r.costoCentavos()).isEqualTo(8100);
		assertThat(r.minimoAplicado()).isFalse();
		assertThat(r.viajeMetros()).isEqualTo(20000);
		assertThat(r.litrosMillilitros()).isEqualTo(2500);
		assertThat(r.factorViaje()).isEqualTo(4);
	}

	@Test
	void cincoKilometrosSoloEntregaCobran41Pesos() {
		// 5 km solo entrega → viaje 10 km / 8 = 1.25 L × $24 = $30 × 1.35 =
		// $40.50 exacto: se redondea HACIA ARRIBA al peso → $41.00 (ADR-056).
		CalculadoraDomicilio.Resultado r = CalculadoraDomicilio.calcular(5000,
				ModoDomicilio.SOLO_ENTREGA, POR_DEFECTO);

		assertThat(r.costoCentavos()).isEqualTo(4100);
		assertThat(r.minimoAplicado()).isFalse();
		assertThat(r.viajeMetros()).isEqualTo(10000);
		assertThat(r.factorViaje()).isEqualTo(2);
	}

	@Test
	void unKilometroCompletoCobraElMinimoDeTreintaPesos() {
		// 1 km → 4 / 8 = 0.5 L × $24 × 1.35 = $16.20 → ceil a peso $17.00,
		// por debajo del mínimo: se cobran $30.00 (plan §5.1.3).
		CalculadoraDomicilio.Resultado r = CalculadoraDomicilio.calcular(1000,
				ModoDomicilio.COMPLETO, POR_DEFECTO);

		assertThat(r.costoCentavos()).isEqualTo(3000);
		assertThat(r.minimoAplicado()).isTrue();
	}

	@Test
	void unKilometroSoloEntregaTambienCobraElMinimo() {
		// 1 km solo entrega → 2 km / 8 = 0.25 L × $24 × 1.35 = $8.10 →
		// ceil $9.00, por debajo del mínimo: se cobran $30.00 (ADR-056).
		CalculadoraDomicilio.Resultado r = CalculadoraDomicilio.calcular(1000,
				ModoDomicilio.SOLO_ENTREGA, POR_DEFECTO);

		assertThat(r.costoCentavos()).isEqualTo(3000);
		assertThat(r.minimoAplicado()).isTrue();
	}

	@Test
	void elRedondeoEsHaciaArribaAlPesoAntesDelMinimo() {
		// 1.852 km → $30.0024 exacto: se redondea HACIA ARRIBA al peso y
		// resulta $31.00, nunca $30.00 (ni hacia abajo ni a la centésima).
		CalculadoraDomicilio.Resultado r = CalculadoraDomicilio.calcular(1852,
				ModoDomicilio.COMPLETO, POR_DEFECTO);

		assertThat(r.costoCentavos()).isEqualTo(3100);
		assertThat(r.minimoAplicado()).isFalse();
	}

	@Test
	void losModosSoloAdmitenCuatroODos() {
		// El factor viaja dentro del enum: no se puede elegir otro número.
		assertThat(ModoDomicilio.COMPLETO.factorViaje()).isEqualTo(4);
		assertThat(ModoDomicilio.SOLO_ENTREGA.factorViaje()).isEqualTo(2);
		assertThat(ModoDomicilio.values()).hasSize(2);
		assertThat(ModoDomicilio.COMPLETO.etiqueta()).isEqualTo("Recoger y entregar");
		assertThat(ModoDomicilio.SOLO_ENTREGA.etiqueta()).isEqualTo("Solo entrega");
	}

	@Test
	void elSnapshotConservaElModoLosParametrosYElDesglose() {
		// Mismo km con gasolina más cara: el cargo nuevo refleja el parámetro…
		CalculadoraDomicilio.Parametros caro = new CalculadoraDomicilio.Parametros(8, 2600, 35,
				3000);
		assertThat(CalculadoraDomicilio.calcular(5000, ModoDomicilio.COMPLETO, caro)
			.costoCentavos()).isEqualTo(8800);

		// …y el snapshot de la orden vieja guarda los parámetros con los que
		// se calculó (la gasolina no reescribe órdenes históricas).
		Map<String, Object> snapshot = CalculadoraDomicilio.snapshot(
				CalculadoraDomicilio.calcular(5000, ModoDomicilio.SOLO_ENTREGA, POR_DEFECTO));
		assertThat(snapshot).containsEntry("modo", "SOLO_ENTREGA")
			.containsEntry("metros_ida", 5000L)
			.containsEntry("precio_litro_centavos", 2400L)
			.containsEntry("factor_viaje", 2)
			.containsEntry("rendimiento_km_l", 8)
			.containsEntry("margen_por_ciento", 35)
			.containsEntry("minimo_centavos", 3000L)
			.containsEntry("costo_centavos", 4100L)
			.containsEntry("minimo_aplicado", false)
			.containsEntry("viaje_metros", 10000L)
			.containsEntry("litros_millilitros", 1250L);
	}

	@Test
	void laDistanciaDebeSerMayorQueCero() {
		assertThatThrownBy(() -> CalculadoraDomicilio.calcular(0, ModoDomicilio.COMPLETO,
				POR_DEFECTO))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("mayor que cero");
		assertThatThrownBy(() -> CalculadoraDomicilio.calcular(-100, ModoDomicilio.COMPLETO,
				POR_DEFECTO))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("mayor que cero");
	}

	@Test
	void elModoYLosParametrosNoPuedenSerNulos() {
		assertThatThrownBy(() -> CalculadoraDomicilio.calcular(5000, null, POR_DEFECTO))
			.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> CalculadoraDomicilio.calcular(5000, ModoDomicilio.COMPLETO,
				null))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void unDesbordeDeDistanciaSeRechazaComoReglaDeNegocio() {
		// Límite superior: la aritmética exacta desborda y nunca se convierte
		// en un monto parcial (spec §7.1).
		assertThatThrownBy(() -> CalculadoraDomicilio.calcular(Long.MAX_VALUE / 2,
				ModoDomicilio.COMPLETO, POR_DEFECTO))
			.isInstanceOf(ReglaNegocioException.class)
			.hasMessageContaining("exceden el rango permitido");
	}

	@Test
	void losParametrosNoPuedenSerInvalidos() {
		assertThatThrownBy(() -> new CalculadoraDomicilio.Parametros(0, 2400, 35, 3000))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CalculadoraDomicilio.Parametros(8, 0, 35, 3000))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CalculadoraDomicilio.Parametros(8, 2400, -1, 3000))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new CalculadoraDomicilio.Parametros(8, 2400, 35, 0))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
