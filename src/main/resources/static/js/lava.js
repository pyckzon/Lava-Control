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
 * Atajos de teclado (UX §8, Tanda B): F3 busca al cliente, F12 ejecuta la
 * acción primaria (guardar la orden), F10 abre la vista previa del ticket
 * (si el botón existe) y Esc cierra en jerarquía —vista previa, nivel 3,
 * nivel 2, panel de domicilio, confirmaciones— devolviendo el foco a quien
 * abrió cada cosa. Esc nunca guarda la orden ni cancela lo capturado: solo
 * usa los botones «Volver» ya existentes. Solo actúan si el elemento existe.
 */
(function () {
	'use strict';

	var nivelAbierto = 0;
	var abridorNivel2 = null;
	var abridorNivel3 = null;
	var focoVistaPrevia = null;
	var focoNivelPendiente = null;

	function botonConTexto(contenedor, texto) {
		var botones = contenedor.querySelectorAll('button');
		for (var i = 0; i < botones.length; i++) {
			if (botones[i].textContent.trim() === texto) {
				return botones[i];
			}
		}
		return null;
	}

	function botonVolver() {
		var zona = document.getElementById('nivel');
		return zona ? botonConTexto(zona, '← Volver') : null;
	}

	function cerrarVistaPrevia(dialogo) {
		if (dialogo && dialogo.open) {
			dialogo.close();
		}
		if (focoVistaPrevia && typeof focoVistaPrevia.focus === 'function') {
			focoVistaPrevia.focus();
		}
		focoVistaPrevia = null;
	}

	function cerrarNivelServicio() {
		if (abridorNivel3) {
			focoNivelPendiente = abridorNivel3.textContent.trim();
		}
		abridorNivel3 = null;
		nivelAbierto = 1;
		var volver = botonVolver();
		if (volver) {
			volver.click();
		}
	}

	function cerrarNivelGrupo() {
		nivelAbierto = 0;
		abridorNivel3 = null;
		var volver = botonVolver();
		if (volver) {
			volver.click();
		}
		if (abridorNivel2 && typeof abridorNivel2.focus === 'function') {
			abridorNivel2.focus();
		}
		abridorNivel2 = null;
	}

	function cerrarPanelDomicilio() {
		var panel = document.getElementById('panel-domicilio');
		if (!panel) {
			return;
		}
		// Solo se oculta el panel: lo capturado (km y cargo adjunto en la
		// nota) permanece en el formulario para el guardado.
		panel.hidden = true;
		var zona = document.getElementById('zona-domicilio');
		if (zona) {
			var boton = document.createElement('button');
			boton.type = 'button';
			boton.className = 'secundario';
			boton.textContent = '+ Servicio a Domicilio';
			boton.setAttribute('hx-get', '/ordenes/domicilio/panel');
			boton.setAttribute('hx-target', '#zona-domicilio');
			boton.setAttribute('hx-swap', 'innerHTML');
			panel.parentNode.insertBefore(boton, panel);
			if (window.htmx && window.htmx.process) {
				window.htmx.process(boton);
			}
			boton.focus();
		}
	}

	document.addEventListener('click', function (evento) {
		var boton = evento.target.closest ? evento.target.closest('button') : null;
		if (!boton) {
			return;
		}
		// M1: abrir la vista previa por clic registra el disparador igual
		// que la vía F10, para devolverle el foco al cerrar.
		if (boton.id === 'boton-vista-previa') {
			focoVistaPrevia = boton;
		}
		if (boton.closest('#nivel1') && boton.hasAttribute('hx-get')) {
			abridorNivel2 = boton;
			// L4: el recambio reemplaza cualquier nivel 3 por un nivel 2.
			nivelAbierto = 1;
			abridorNivel3 = null;
		}
		else if (boton.closest('#nivel') && boton.hasAttribute('hx-get')) {
			if (boton.textContent.indexOf('Volver') !== -1) {
				nivelAbierto = boton.getAttribute('hx-get').indexOf('grupo=') !== -1 ? 1 : 0;
				abridorNivel3 = null;
				if (nivelAbierto === 0) {
					abridorNivel2 = null;
				}
			}
			else {
				abridorNivel3 = boton;
				nivelAbierto = 2;
			}
		}
		if (evento.target.closest && evento.target.closest('[data-cerrar-vista-previa]')) {
			cerrarVistaPrevia(document.getElementById('vista-previa-ticket'));
		}
	});

	document.addEventListener('htmx:afterSwap', function (evento) {
		var destino = evento.detail && evento.detail.target;
		if (destino && destino.id === 'contenido-vista-previa') {
			var dialogo = document.getElementById('vista-previa-ticket');
			if (dialogo && !dialogo.open && typeof dialogo.showModal === 'function') {
				dialogo.showModal();
			}
		}
		if (destino && destino.id === 'nivel' && focoNivelPendiente) {
			var boton = botonConTexto(destino, focoNivelPendiente);
			if (boton) {
				boton.focus();
			}
			focoNivelPendiente = null;
		}
	});

	document.addEventListener('keydown', function (evento) {
		if (evento.key === 'F3') {
			var buscador = document.getElementById('buscar-cliente');
			if (buscador) {
				evento.preventDefault();
				buscador.focus();
				buscador.select();
			}
		}
		else if (evento.key === 'F10') {
			var botonVistaPrevia = document.getElementById('boton-vista-previa');
			if (botonVistaPrevia) {
				evento.preventDefault();
				focoVistaPrevia = document.activeElement;
				botonVistaPrevia.click();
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
			var dialogo = document.getElementById('vista-previa-ticket');
			if (dialogo && dialogo.open) {
				evento.preventDefault();
				cerrarVistaPrevia(dialogo);
			}
			else if (nivelAbierto >= 2) {
				evento.preventDefault();
				cerrarNivelServicio();
			}
			else if (nivelAbierto >= 1) {
				evento.preventDefault();
				cerrarNivelGrupo();
			}
			else if (document.getElementById('panel-domicilio')
					&& !document.getElementById('panel-domicilio').hidden) {
				evento.preventDefault();
				cerrarPanelDomicilio();
			}
			else {
				var abiertos = document.querySelectorAll('details.confirmacion[open]');
				for (var i = 0; i < abiertos.length; i++) {
					abiertos[i].removeAttribute('open');
				}
			}
		}
	});

	var dialogoVista = document.getElementById('vista-previa-ticket');
	if (dialogoVista && typeof dialogoVista.addEventListener === 'function') {
		// El Esc nativo del <dialog> pasa por el mismo cierre con foco.
		dialogoVista.addEventListener('cancel', function (evento) {
			evento.preventDefault();
			cerrarVistaPrevia(dialogoVista);
		});
	}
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

/*
 * Día de entrega (ADR-057): las casillas L M M J V S fijan la fecha a la
 * próxima ocurrencia de ese día contando desde HOY, donde "hoy" lo dice el
 * servidor en data-hoy —en la zona del negocio, con el mismo reloj que
 * valida— para que la interfaz y el dominio nunca discrepen. Si la ocurrencia
 * cae en HOY y la nota no tiene lavado express, la entrega hoy no aplica y la
 * casilla salta a la próxima semana (+7 días); con express, hoy sí. El campo
 * de fecha sigue siendo editable a mano y, sin JS, es el servidor quien
 * valida. Además, cuando HTMX repinta la nota, la celda que tenía el foco lo
 * recupera con su cursor: los identificados de campo son estables
 * (fila-3-peso), así que el repinto no roba lo que se estaba escribiendo.
 * Todo degrada sin JS: el campo de fecha sigue funcionando y las casillas se
 * quedan como están.
 */
(function () {
	'use strict';

	var campoFecha = document.getElementById('fecha-entrega');
	var casillas = Array.prototype.slice.call(document.querySelectorAll('.casilla-dia'));
	var panelDia = document.querySelector('.dia-entrega[data-hoy]');

	function marcarFecha() {
		if (!campoFecha || !casillas.length) {
			return;
		}
		var partes = (campoFecha.value || '').split('-');
		var dia = partes.length === 3
			? new Date(Number(partes[0]), Number(partes[1]) - 1, Number(partes[2])).getDay()
			: -1;
		casillas.forEach(function (casilla) {
			var activa = Number(casilla.getAttribute('data-dia')) === dia;
			casilla.classList.toggle('activa', activa);
			casilla.setAttribute('aria-pressed', activa ? 'true' : 'false');
		});
	}

	/*
	 * HOY en la zona del negocio, según data-hoy (ISO) que renderiza el
	 * servidor; sin el atributo se degrada a la fecha del navegador para no
	 * romper la casilla (ADR-057).
	 */
	function hoyBase() {
		var texto = (panelDia && panelDia.getAttribute('data-hoy')) || '';
		var partes = texto.split('-');
		if (partes.length === 3) {
			return new Date(Number(partes[0]), Number(partes[1]) - 1, Number(partes[2]));
		}
		var ahora = new Date();
		return new Date(ahora.getFullYear(), ahora.getMonth(), ahora.getDate());
	}

	/*
	 * ¿La nota actual contiene una línea viva de lavado express? El express
	 * es por kilo, así que manda el peso de la fila; la cantidad solo cuenta
	 * si es un campo visible —en las filas por kilo el de cantidad es un
	 * oculto con el default 1 y no dice nada— (ADR-057).
	 */
	function incluyeExpress() {
		var id = (panelDia && panelDia.getAttribute('data-express')) || '';
		if (!id) {
			return false;
		}
		var servicios = document.querySelectorAll('input[name$="].servicioId"]');
		for (var i = 0; i < servicios.length; i++) {
			var campo = servicios[i];
			if (campo.value !== id) {
				continue;
			}
			var indice = campo.name.substring('lineas['.length, campo.name.indexOf(']'));
			if (numeroDe('lineas[' + indice + '].pesoGramos') > 0) {
				return true;
			}
			var cantidad = document.querySelector(
					'input[name="lineas[' + indice + '].cantidad"]:not([type="hidden"])');
			if (cantidad && numero(cantidad.value) > 0) {
				return true;
			}
		}
		return false;
	}

	/** El número de un campo de la nota; vacío, malo o negativo = 0. */
	function numeroDe(nombre) {
		var campo = document.querySelector('input[name="' + nombre + '"]');
		return campo ? numero(campo.value) : 0;
	}

	function numero(valor) {
		var convertido = parseFloat(String(valor == null ? '' : valor).replace(',', '.'));
		return convertido > 0 ? convertido : 0;
	}

	if (campoFecha && casillas.length) {
		casillas.forEach(function (casilla) {
			casilla.addEventListener('click', function () {
				if (casilla.disabled) {
					return;
				}
				var objetivo = Number(casilla.getAttribute('data-dia'));
				var hoy = hoyBase();
				var delta = (objetivo - hoy.getDay() + 7) % 7;
				if (delta === 0 && !incluyeExpress()) {
					// HOY sin express: la entrega pasa a la próxima semana;
					// el servidor exige exactamente lo mismo (ADR-057).
					delta = 7;
				}
				var fecha = new Date(hoy.getFullYear(), hoy.getMonth(), hoy.getDate() + delta);
				var mes = String(fecha.getMonth() + 1);
				var dia = String(fecha.getDate());
				campoFecha.value = fecha.getFullYear() + '-'
					+ (mes.length < 2 ? '0' + mes : mes) + '-'
					+ (dia.length < 2 ? '0' + dia : dia);
				marcarFecha();
			});
		});
		campoFecha.addEventListener('change', marcarFecha);
	}

	// Foco y cursor de la celda que dispara la vista previa, tras el repinto.
	var focoPendiente = null;

	document.addEventListener('htmx:beforeSwap', function (evento) {
		var activo = document.activeElement;
		if (!activo || !activo.id || !evento.detail || !evento.detail.target
				|| !evento.detail.target.contains
				|| !evento.detail.target.contains(activo)) {
			return;
		}
		var inicio = null;
		var fin = null;
		try {
			inicio = activo.selectionStart;
			fin = activo.selectionEnd;
		}
		catch (ex) {
			// Campos sin cursor (fechas, números): solo se recupera el foco.
		}
		focoPendiente = { id: activo.id, inicio: inicio, fin: fin };
	});

	document.addEventListener('htmx:afterSwap', function () {
		var pendiente = focoPendiente;
		focoPendiente = null;
		if (!pendiente) {
			return;
		}
		var campo = document.getElementById(pendiente.id);
		if (!campo) {
			return;
		}
		campo.focus();
		if (typeof campo.setSelectionRange === 'function' && pendiente.inicio !== null) {
			try {
				campo.setSelectionRange(pendiente.inicio, pendiente.fin);
			}
			catch (ex) {
				// El navegador no admite selección en ese tipo de campo.
			}
		}
	});

	/*
	 * Al elegir o crear el cliente, el foco salta al primer botón de servicio
	 * (ADR-058): la siguiente acción de la operadora es agregar líneas. Se
	 * escucha afterSwap y oobAfterSwap porque la tarjeta de cliente llega por
	 * cualquiera de los dos caminos (búsqueda o alta rápida).
	 */
	function enfocarPrimerServicio(evento) {
		var destino = evento.detail && evento.detail.target;
		if (!destino || destino.id !== 'cliente-seleccionado') {
			return;
		}
		var primerServicio = document.querySelector('#nivel1 button');
		if (primerServicio) {
			primerServicio.focus();
		}
	}
	document.addEventListener('htmx:afterSwap', enfocarPrimerServicio);
	document.addEventListener('htmx:oobAfterSwap', enfocarPrimerServicio);
})();

/*
 * Nivel 1 expandido (Fase 1.1): el botón grande del grupo elegido se pinta
 * como primario mientras su nivel 2 está abierto; «Volver» lo apaga. Solo
 * presentación: sin JS, los botones quedan en su estado base.
 */
(function () {
	'use strict';

	function marcarExpandidos(clase) {
		var botones = document.querySelectorAll('#nivel1 button');
		for (var i = 0; i < botones.length; i++) {
			botones[i].classList.toggle('activo', botones[i] === clase);
			botones[i].setAttribute('aria-expanded', botones[i] === clase ? 'true' : 'false');
		}
	}

	document.addEventListener('click', function (evento) {
		var botonNivel1 = evento.target.closest ? evento.target.closest('#nivel1 button') : null;
		if (botonNivel1) {
			marcarExpandidos(botonNivel1);
			return;
		}
		var volver = evento.target.closest
			? evento.target.closest('#nivel button')
			: null;
		if (volver && volver.textContent.indexOf('Volver') !== -1) {
			marcarExpandidos(null);
		}
	});
})();

/*
 * «Pago total» (Fase 2, rediseño ADR-061): en efectivo rellena el monto
 * recibido con el total que muestra la nota y dispara el cambio (el
 * servidor recalcula promo/aplicado/cambio/saldo); con tarjeta o
 * transferencia el aplicado ya es el total en el servidor, solo se
 * repinta. Sin JS el campo se teclea a mano.
 */
(function () {
	'use strict';

	document.addEventListener('click', function (evento) {
		var boton = evento.target.closest
			? evento.target.closest('#boton-pago-total') : null;
		if (!boton) {
			return;
		}
		var total = document.querySelector('.total-caja span');
		var campo = document.getElementById('pago-recibido');
		var metodo = document.getElementById('pago-metodo');
		if (total && campo) {
			if (metodo && metodo.value && metodo.value !== 'EFECTIVO') {
				metodo.dispatchEvent(new Event('change', { bubbles: true }));
				return;
			}
			campo.value = total.textContent.replace('$', '').replace(/,/g, '').trim();
			campo.dispatchEvent(new Event('change', { bubbles: true }));
			campo.focus();
		}
	});
})();
