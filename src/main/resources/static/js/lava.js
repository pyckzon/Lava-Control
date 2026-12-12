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
