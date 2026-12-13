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
