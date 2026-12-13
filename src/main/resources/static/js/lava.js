/*
 * Envía el token CSRF de Spring Security en cada petición de HTMX.
 *
 * Las lecturas (buscar, seleccionar) no lo necesitan, pero las mutaciones sí:
 * el alta rápida de cliente desde la captura de la orden es un POST. El token
 * y el nombre de la cabecera los pone la plantilla como <meta>.
 */
(function () {
	'use strict';

	document.addEventListener('htmx:configRequest', function (evento) {
		var token = document.querySelector('meta[name="_csrf"]');
		var cabecera = document.querySelector('meta[name="_csrf_header"]');
		if (token && cabecera) {
			evento.detail.headers[cabecera.getAttribute('content')] = token.getAttribute('content');
		}
	});
})();

/*
 * Endurecimiento de HTMX (spec §14.1): sin evaluación de atributos
 * hx-on:/js:, sin ejecutar scripts que traigan las respuestas y sin inyectar
 * los estilos del indicador de carga. Se fija aquí, después de cargar HTMX y
 * antes de que la página procese peticiones; no afecta los swaps innerHTML /
 * outerHTML ni el OOB que sí usan esta aplicación.
 */
(function () {
	'use strict';

	if (window.htmx && window.htmx.config) {
		window.htmx.config.allowEval = false;
		window.htmx.config.allowScriptTags = false;
		window.htmx.config.includeIndicatorStyles = false;
	}
})();

/*
 * Atajos de teclado de la Fase 1 (UX §8): F3 busca al cliente, F12 ejecuta la
 * acción primaria de la pantalla (guardar la orden) y Esc cierra los
 * diálogos de confirmación. F10 (vista previa del ticket) llega cuando
 * existan los tickets. Solo actúan si el elemento existe en la página; el
 * código vive en este archivo local para no requerir JS inline.
 */
(function () {
	'use strict';

	document.addEventListener('keydown', function (evento) {
		if (evento.key === 'F3') {
			var buscador = document.getElementById('buscar-cliente');
			if (buscador) {
				evento.preventDefault();
				buscador.focus();
				buscador.select();
			}
		}
		else if (evento.key === 'F12') {
			var guardar = document.getElementById('guardar');
			if (guardar) {
				evento.preventDefault();
				guardar.click();
			}
		}
		else if (evento.key === 'Escape') {
			var abiertos = document.querySelectorAll('details.confirmacion[open]');
			for (var i = 0; i < abiertos.length; i++) {
				abiertos[i].removeAttribute('open');
			}
		}
	});
})();

/*
 * Captura del catálogo (reporte UX aprobado). Todo degrada a visible y
 * funcional si no hay JavaScript: el bloque «Otras reglas» solo se oculta y
 * se deshabilita cuando sí hay JS y el tipo no es por kilo (nunca si trae un
 * error), la fila de «Agregar precio» nace visible y los errores ya vienen
 * marcados desde el servidor.
 *
 * Sin JS inline: este archivo local es el único dueño de estos comportamientos.
 */
(function () {
	'use strict';

	function todos(selector) {
		return Array.prototype.slice.call(document.querySelectorAll(selector));
	}

	// 1) «Otras reglas»: solo para el tipo por kilo. `hidden` saca los campos
	//    del tabulador y `disabled` los deja de enviar; si el bloque trae un
	//    error del servidor, se queda visible y habilitado para que el campo
	//    se pueda corregir (revisión M2).
	var bloqueReglas = document.getElementById('otras-reglas');
	var selectorTipo = document.getElementById('nuevo-tipo');

	function camposDeReglas() {
		return bloqueReglas
			? todos('#otras-reglas input, #otras-reglas select, #otras-reglas textarea')
			: [];
	}

	function habilitarReglas(habilitar) {
		camposDeReglas().forEach(function (campo) {
			campo.disabled = !habilitar;
		});
	}

	function actualizarReglas() {
		if (!bloqueReglas || !selectorTipo) {
			return;
		}
		if (bloqueReglas.querySelector('[aria-invalid="true"]')) {
			bloqueReglas.hidden = false;
			habilitarReglas(true);
			return;
		}
		var ocultar = selectorTipo.value !== bloqueReglas.getAttribute('data-solo-tipo');
		bloqueReglas.hidden = ocultar;
		habilitarReglas(!ocultar);
	}
	if (selectorTipo) {
		selectorTipo.addEventListener('change', actualizarReglas);
		actualizarReglas();
	}

	// 2) Ayuda de «¿Cómo se cobra este servicio?»: una por opción; sin
	//    selección (o sin JS) se ven todas.
	var ayudas = todos('#ayudas-tipo [data-tipo]');
	function actualizarAyuda() {
		if (!ayudas.length) {
			return;
		}
		var elegido = selectorTipo ? selectorTipo.value : '';
		ayudas.forEach(function (parrafo) {
			parrafo.hidden = elegido !== '' && parrafo.getAttribute('data-tipo') !== elegido;
		});
	}
	if (selectorTipo) {
		selectorTipo.addEventListener('change', actualizarAyuda);
		actualizarAyuda();
	}

	// 3) «Agregar precio»: muestra la fila nueva al pie. Si la fila venía con
	//    un error del servidor no se oculta, para no esconder el motivo.
	todos('[data-mostrar]').forEach(function (boton) {
		var destino = document.getElementById(boton.getAttribute('data-mostrar'));
		if (!destino) {
			return;
		}
		if (!destino.querySelector('[aria-invalid="true"]')) {
			destino.hidden = true;
		}
		boton.addEventListener('click', function () {
			destino.hidden = false;
			var primero = destino.querySelector('input');
			if (primero) {
				primero.focus();
			}
		});
	});

	// 4) Tras un envío fallido, el foco cae en el primer campo con error.
	var primeroConError = document.querySelector('[aria-invalid="true"]');
	if (primeroConError) {
		primeroConError.focus();
	}

	// 5) Anti doble clic: al enviar, cada botón de guardar se deshabilita y
	//    dice «Guardando…». El envío ya está en marcha; solo se evita el
	//    segundo. El texto original queda en `data-texto` para poder
	//    restaurarlo si la página vuelve de la caché del navegador (L5).
	document.addEventListener('submit', function (evento) {
		var formulario = evento.target;
		if (!formulario || formulario.tagName !== 'FORM') {
			return;
		}
		var botones = formulario.querySelectorAll('button[type="submit"]');
		for (var i = 0; i < botones.length; i++) {
			botones[i].setAttribute('data-texto', botones[i].textContent);
			botones[i].disabled = true;
			botones[i].textContent = 'Guardando…';
		}
	}, true);

	window.addEventListener('pageshow', function (evento) {
		if (!evento.persisted) {
			return;
		}
		todos('button[data-texto]').forEach(function (boton) {
			boton.textContent = boton.getAttribute('data-texto');
			boton.removeAttribute('data-texto');
			boton.disabled = false;
		});
	});
})();
