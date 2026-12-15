package com.lavacontrol.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parámetros del costo de domicilio (spec §5.1.3 del plan, ADR-055). Son
 * configuración neutral del sistema —no datos del negocio— y viven en
 * {@code lava.domicilio} con sus valores por defecto: la fórmula es
 * {@code max(minimo, ceil_a_peso(km_ida × factor / rendimiento × precio_litro
 * × (1 + margen)))}. El factor <strong>no</strong> vive aquí: lo pone el modo
 * de entrega elegido en el panel —4 o2, ADR-056—. El operador no puede
 * cambiar estos parámetros desde la pantalla; un cambio posterior no altera
 * órdenes históricas porque cada orden guarda su snapshot en
 * {@code domicilio_detalle}.
 *
 * <p>Clase mutable a propósito: las pruebas cambian un parámetro entre dos
 * órdenes para demostrar que el snapshot de la primera queda intacto.</p>
 */
@ConfigurationProperties(prefix = "lava.domicilio")
public class LavaDomicilioProperties {

	/** Rendimiento del vehículo en km por litro (8 por defecto). */
	private int rendimientoKmL = 8;

	/** Precio de la gasolina en centavos por litro ($24.00 por defecto). */
	private long precioLitroCentavos = 2400;

	/** Margen de mantenimiento en porcentaje (35 % por defecto). */
	private int margenPorCiento = 35;

	/** Mínimo de cobro en centavos ($30.00 por defecto). */
	private long minimoCentavos = 3000;

	public int getRendimientoKmL() {
		return this.rendimientoKmL;
	}

	public void setRendimientoKmL(int rendimientoKmL) {
		this.rendimientoKmL = rendimientoKmL;
	}

	public long getPrecioLitroCentavos() {
		return this.precioLitroCentavos;
	}

	public void setPrecioLitroCentavos(long precioLitroCentavos) {
		this.precioLitroCentavos = precioLitroCentavos;
	}

	public int getMargenPorCiento() {
		return this.margenPorCiento;
	}

	public void setMargenPorCiento(int margenPorCiento) {
		this.margenPorCiento = margenPorCiento;
	}

	public long getMinimoCentavos() {
		return this.minimoCentavos;
	}

	public void setMinimoCentavos(long minimoCentavos) {
		this.minimoCentavos = minimoCentavos;
	}

}
