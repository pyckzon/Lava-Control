package com.lavacontrol.catalogo;

/**
 * Alta de un servicio desde {@code /catalogo}. Los campos numéricos viajan
 * como texto tal como llegan del formulario: quien los valida y los convierte
 * es {@link CatalogoService}, para que una regla no viva en dos lados.
 *
 * <p>La variante es opcional: si se deja en blanco el servicio se guarda como
 * borrador y se le agrega precio después; si se captura, el servicio queda
 * vendible en el mismo alta.</p>
 *
 * @param varianteNombre  nombre de la variante inicial, o vacío
 * @param variantePrecio  precio en centavos como texto, o vacío
 * @param varianteComision comisión en centavos como texto, opcional
 */
public record AltaServicio(
		String nombre,
		String tipo,
		String minimoGramos,
		String minimoCentavos,
		String varianteNombre,
		String variantePrecio,
		String varianteComision) {

	/** {@code true} si el alta trae al menos un campo de variante capturado. */
	public boolean conVariante() {
		return !vacio(varianteNombre) || !vacio(variantePrecio) || !vacio(varianteComision);
	}

	private static boolean vacio(String valor) {
		return valor == null || valor.isBlank();
	}

}
