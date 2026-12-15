# UX Fase 1 — Guía de diseño e interacción

**Proyecto:** Lava-Control · Limpio & Liso Lavandería  
**Versión:** 1.0 · **Estado:** borrador para revisión del Architect  
**Año:** 2026 · **Idioma:** español (es-MX) · **Moneda:** MXN  
**Sin HTML, CSS ni Java.** Esta guía especifica comportamiento, copy y estructura.

---

## 1. Principios de diseño (usuarios no técnicos)

1. **Una acción primaria por pantalla.** Cada pantalla tiene un botón principal claramente diferenciado (guardar, autorizar, entregar). Las acciones secundarias (cancelar, volver, editar) son menos visuales.
2. **Español claro, sin tecnicismos.** No se muestran códigos de error, nombres de tablas, trazas ni mensajes del servidor. Todo lo que lea el usuario debe ser comprensible para Operadora 1, Operadora 2 o el dueño sin instrucción previa.
3. **Prevención antes que corrección.** Validar al salir de cada campo y antes de guardar. Si un campo es obligatorio o tiene un mínimo (5 kg de lavado, $75 de secado), avisar antes de permitir el siguiente paso.
4. **Confirmaciones solo para acciones destructivas.** Cancelar orden, desactivar usuario, rechazar costura. Nunca pedir confirmación para guardar una orden o cambiar a EN_PROCESO.
5. **Teclado primero.** Toda operación debe completarse sin mouse: Tab, Enter, atajos de función y foco visible en todo momento. El mostrador tiene interrupciones y a veces se usa con guantes.
6. **Objetivos táctiles ≥ 44 px.** Botones y campos activables lo bastante grandes para tocar sin precisión.
7. **Fuente base ≥ 16 px.** Lectura rápida a distancia del mostrador.
8. **Contraste AA (≥ 4.5:1).** Texto sobre fondo y estados (error, éxito, advertencia) diferenciables sin depender solo del color.
9. **Mensajes junto al campo.** Los errores de validación aparecen bajo el campo correspondiente y también en un resumen arriba del formulario.
10. **Feedback inmediato.** Cada acción significativa muestra estado: cargando, éxito, error o vacío. Nunca una pantalla en blanco sin aviso.
11. **No exponer lógica interna.** No se muestran IDs internos, timestamps, snapshots de precio ni nombres de módulos. El folio `LAV-AAAA-000001` es el único identificador visible al usuario.

---

## 2. Personas y contexto de uso

| Persona | Quién es | Contexto | Necesita ver | No debe ver |
|---|---|---|---|---|
| **Operadora** | Operadora 1 o Operadora 2, maneja caja | Mostrador con interrupciones, clientes esperando, prisa, posible uso con guantes | Nueva orden, buscar cliente, detalle de orden, entregar, mis órdenes del día | Catálogo de precios editable, usuarios, auditoría, comisiones ajenas, gastos, tarjetas |
| **Administrador** | Dueño o encargado | Oficina/mostrador, configura el negocio | Catálogo, precios, usuarios, autorización de costura, auditoría, soporte | Ninguna restricción de negocio, pero no borra movimientos financieros |
| **Soporte** | Técnico ocasional | Diagnóstico de PC, impresora, respaldo | Versión, estado de base, estado de impresora, logs sin PII | Precios, pagos, saldos, comisiones, datos de clientes, dinero |

**Restricciones del entorno:** una sola PC Windows 11, sin internet, impresora térmica 80 mm USB (48 columnas), navegador en localhost, posible corte de luz. La interfaz debe ser operable sin ratón y recuperable tras apagón.

---

## 3. Mapa de navegación (rutas de la spec §14)

| Ruta | Pantalla | Operador | Administrador | Soporte |
|---|---|---|---|---|
| `/setup` | Datos del negocio y alta del primer administrador (una sola vez) | — | — | — |
| `/login` | Acceso con usuario y contraseña | ✅ | ✅ | ✅ |
| `/` | Panel del día: órdenes de hoy, accesos rápidos | ✅ | ✅ | — |
| `/clientes` | Lista, búsqueda por nombre/teléfono, alta y edición | ✅ | ✅ | — |
| `/clientes/{id}` | Ficha del cliente e historial de órdenes | ✅ | ✅ | — |
| `/ordenes/nueva` | Captura de orden: cliente, líneas, peso, cargas, total | ✅ | ✅ | — |
| `/ordenes` | Búsqueda por folio, cliente, teléfono, estado, fecha | ✅ | ✅ | — |
| `/ordenes/{folio}` | Detalle de orden, estados, tickets, reimpresión | ✅ | ✅ | — |
| `/ordenes/{folio}/editar` | Modificar líneas si la orden está RECIBIDA o EN_PROCESO | ✅ | ✅ | — |
| `/autorizaciones` | Cola de costura pendiente de autorizar | — | ✅ | — |
| `/catalogo` | Servicios, variantes, precios, promoción (solo lectura en F1) | — | ✅ | — |
| `/usuarios` | Alta, baja lógica, rol, reset de contraseña | — | ✅ | — |
| `/negocio` | Nombre, dirección, teléfono y lema del negocio | — | ✅ | — |
| `/auditoria` | Consulta y verificación de cadena de hash | — | ✅ | — |
| `/soporte` | Versión, estado de base e impresora, sin PII | — | ✅ | ✅ |

**Nota:** en Fase 1 la promoción de miércoles está configurada pero **no se aplica**; el catálogo es de solo lectura para el operador. Los precios, anticipo, saldo y domicilio existen en la base con valor 0, pero la lógica de cobro llega en Fase 2.

---

## 4. Flujo de captura de orden

### Recomendación: una sola página con vista previa inline

**No usar asistente multipaso.** Justificación:
- El mostrador tiene interrupciones constantes; un asistente obliga a recordar en qué paso se quedó.
- La operadora necesita ver el total acumulado en todo momento para comunicarlo al cliente.
- Agregar líneas, cambiar peso o cargas debe ser reversible sin "volver atrás".
- Una sola página reduce clics y mantiene el contexto visible (cliente + líneas + total + botón guardar).

### Secuencia paso a paso

1. **Entrar a nueva orden.** Foco inicial en el campo de búsqueda de cliente.
2. **Buscar o crear cliente.** Escribir nombre o teléfono. Si aparece coincidencia, seleccionar. Si no, botón "Crear cliente nuevo" que abre formulario inline (nombre obligatorio, teléfono obligatorio, dirección opcional). Al crear, el cliente queda seleccionado automáticamente.
3. **Agregar líneas.** Buscador de servicios del catálogo. Al seleccionar uno, se muestran variantes (si las hay) y el campo de cantidad o peso según el tipo:
   - `POR_KG` (lavado, express, secado): campo de peso en kg, mínimo 5 kg para lavado/express; secado se pesa ya seco y tiene mínimo de cobro $75. Si la báscula no está a la mano, la casilla **«Aún no lo peso»** del panel de Secado deja la línea marcada «Por pesar» —sin importe— hasta que se capturen los kilos (ADR-056).
   - `POR_TAMANO` / `POR_PIEZA` / `POR_PIEZA_GRANDE`: selector de variante y campo de cantidad.
   - `PRECIO_VARIABLE` (costura): campo de monto capturado por el operador y descripción; la línea queda **pendiente de autorización** y la orden no puede pasar a EN_PROCESO mientras haya líneas sin autorizar.
   - Cada línea muestra precio unitario y subtotal calculados al instante. El número de cargas es editable (default 1) solo en lavado y secado.
   - **Domicilio:** kilómetros de ida y selector «¿Qué se hará?» — *Recoger y entregar* (ida y vuelta) o *Solo entrega* (la mitad)—; el costo se recalcula al cambiar de modo (ADR-056).
4. **Vista previa del total.** Subtotal, ahorro por promoción (0 en Fase 1), domicilio (0 en Fase 1), IVA incluido informativo, total. Siempre visible, anclado.
5. **Guardar e imprimir.** Botón principal "Guardar e imprimir". Al guardar se genera el folio `LAV-AAAA-000001`, se crean los tres trabajos de impresión (CLIENTE, CONTROL, CANASTA) en estado PENDIENTE y se procesan. Si la impresora falla, la orden queda guardada y se ofrece "Reimprimir".
6. **Confirmación de éxito.** Pantalla o mensaje: "Orden LAV-2026-000001 guardada. Tres copias enviadas a la impresora." con enlace al detalle.

**Atajos definidos en la spec §8.2:** F3 buscar cliente, F10 vista previa del ticket, F12 guardar/cobrar, Esc cancelar edición.

---

## 5. Wireframes (descripciones estructuradas y ASCII)

### 5.1 Login (`/login`)

```
┌─────────────────────────────────────┐
│  Lava-Control                       │
│  Sistema de control de lavandería   │
├─────────────────────────────────────┤
│                                     │
│         Acceso al sistema           │
│                                     │
│  Usuario: [ op.uno ]                │
│  Contraseña: [ ••••••••••••   ]     │
│                                     │
│  [ Iniciar sesión ]   (primario)    │
│                                     │
│  ¿Primera vez? Configurar el sistema│
│                                     │
└─────────────────────────────────────┘
```
- Foco inicial: campo Usuario.
- Enter en contraseña = iniciar sesión.
- Error: "Usuario o contraseña incorrectos" (sin revelar si el usuario existe).

### 5.1.1 Configuración inicial (`/setup`, solo la primera vez)

Primera pantalla de una instalación nueva. Captura, en un solo envío, **los
datos del negocio y el primer administrador** (ADR-045). Si ya existe algún
usuario, la ruta responde 404 y nunca se muestra.

```
┌──────────────────────────────────────────────┐
│  Configuración inicial                       │
│  Estos datos aparecen en el ticket.          │
├──────────────────────────────────────────────┤
│  Datos del negocio                           │
│  Nombre:     [ Mi lavandería        ]        │
│  Dirección:  [ Calle y número       ]        │
│  Teléfono:   [ 000 000 0000         ]        │
│  Lema:       [ (opcional)           ]        │
├──────────────────────────────────────────────┤
│  Primer administrador                        │
│  Nombre:     [                      ]        │
│  Usuario:    [                      ]        │
│  Contraseña: [                      ]        │
│  Repetir:    [                      ]        │
│                                              │
│  [ Guardar y entrar ]   (primario)           │
└──────────────────────────────────────────────┘
```

- Todo obligatorio salvo el lema. Los errores se muestran junto al campo y en
  el resumen superior; un error no guarda **nada** (ni negocio ni usuario).
- El teléfono admite dígitos, espacios, `+`, `-` y paréntesis.
- Al guardar: "Listo. Ya puedes entrar con tu usuario." y se redirige al acceso.
- Después del setup, estos datos se editan en `/negocio` (solo Administrador) y
  el cambio queda auditado.

### 5.2 Panel del día (`/`)

```
┌──────────────────────────────────────────────┐
│  Panel del día — 08/12/2026                  │
│  Usuario: Op. 1                              │
├──────────────┬──────────────┬────────────────┤
│ Órdenes hoy  │ Pendientes   │ Accesos        │
│ 12           │ 4 RECIBIDA   │ Nueva orden    │
│              │ 2 EN_PROCESO │ Buscar orden   │
│              │ 1 LISTA      │ Clientes       │
└──────────────┴──────────────┴────────────────┘
```
- Tarjetas resumen con conteos por estado.
- Botón primario: "Nueva orden".
- Foco inicial: botón Nueva orden.

### 5.3 Nueva orden (`/ordenes/nueva`)

```
┌──────────────────────────────────────────────┐
│  Nueva orden                                 │
├──────────────────────────────────────────────┤
│  Cliente: [ buscar nombre o tel... ][F3]     │
│      └─► [ María López García ]  tel: 555-01 │
│  [ Crear cliente nuevo ]                     │
├──────────────────────────────────────────────┤
│  Servicio         Variante      Peso/Cant.   │
│  Lavado de ropa   Normal        [ 6.2 kg ]   │
│                                                │
│  [ + Agregar línea ]                         │
├──────────────────────────────────────────────┤
│  Línea   Servicio              Subtotal       │
│  1       Lavado 6.2 kg         $124.00       │
│                                                │
│  Resumen:                                      │
│  Subtotal ................ $124.00           │
│  IVA incluido (info) ..... $17.10            │
│  Total ................... $124.00           │
├──────────────────────────────────────────────┤
│  [ Vista previa del ticket F10 ]             │
│  [ Guardar e imprimir F12 ]   (primario)     │
│  [ Cancelar ]                                │
└──────────────────────────────────────────────┘
```
- Mensajes de error bajo cada campo (ej. "Mínimo 5 kg para lavado").
- Si hay costura sin autorizar: aviso rojo "Esta orden tiene costura pendiente de autorización. No se puede pasar a proceso hasta que el administrador la autorice."

#### Cliente: buscar o crear en línea

El bloque de cliente tiene tres estados y nunca saca a la operadora de la nota:

1. **Buscando.** Escribe nombre o teléfono; los resultados (máx. 20) aparecen
   debajo y Enter selecciona. No recarga la página ni pierde lo capturado.
2. **Sin resultados.** "No hay clientes con ese nombre o teléfono" y el formulario
   de alta desplegado: nombre y teléfono obligatorios, dirección opcional,
   `[ Guardar cliente ]`.
3. **Teléfono repetido.** Si el número ya existe, se muestran esos clientes y dos
   botones: `[ Usar este cliente ]` y `[ Crear de todos modos ]`. No se bloquea:
   una casa comparte teléfono.

Al guardar, el cliente queda seleccionado y la nota sigue igual: las líneas ya
capturadas no se pierden. El alta queda auditada con el usuario que la hizo.

### 5.4 Detalle de orden (`/ordenes/{folio}`)

```
┌──────────────────────────────────────────────┐
│  Orden LAV-2026-000001                       │
├──────────────────────────────────────────────┤
│  Cliente: María López García   tel: 555-0123 │
│  Estado: RECIBIDA      Fecha: 08/12/2026     │
│  Creadora: Op. 1                             │
├──────────────────────────────────────────────┤
│  1 Lavado de ropa 6.2 kg ............ $124.00│
│  2 Planchado normal x 2 ............... $30.00│
│                                                │
│  Total ............................ $154.00   │
├──────────────────────────────────────────────┤
│  Historial:                                    │
│  08/12 09:12 - Creada por Op. 1 (RECIBIDA)   │
│                                                │
│  [ Cambiar a EN_PROCESO ] [ Modificar orden ]   │
│  [ Reimprimir tickets ]                       │
│                                                │
│  (Solo admin) [ Cancelar orden con motivo ]   │
└──────────────────────────────────────────────┘
```
- ENTREGADA bloqueada hasta saldo = 0 (Fase 2). En Fase 1 se muestra pero no se puede entregar con saldo pendiente.

### 5.5 Catálogo y precios (`/catalogo`) — solo Administrador

```
┌──────────────────────────────────────────────┐
│  Catálogo de servicios y precios             │
├──────────────────────────────────────────────┤
│  Servicio        Tipo      Precio    Estado  │
│  Lavado de ropa  Por kg    $20.00/kg Activo  │
│                  Mínimo: 5 kg                │
│  Secado          Por kg    $15.00/kg Activo  │
│                  Mínimo de cobro: $75        │
│  Planchado       Por pieza Normal $15 Activo │
│                            Grande  $30       │
│                            Extra   $60       │
│  Costura         Variable  — (autorizar) Act.│
│  Vestido         Por pieza —        Borrador │
├──────────────────────────────────────────────┤
│  [ + Nuevo servicio ] [ Editar ]             │
│  Cambios quedan auditados (antes / después)  │
└──────────────────────────────────────────────┘
```
- El operador no ve esta pantalla.
- Un servicio en **Borrador** (sin precio) se guarda y se completa después; **no
  aparece** en la captura de órdenes hasta tener precio.
- Si una edición falla, lo capturado se muestra en una tarjeta **«Corregir»** con
  el servicio o la variante a la que pertenece, nunca en «Nuevo servicio»: así un
  segundo clic no crea un duplicado.
- No se puede activar un servicio sin precio: el botón Activar aparece
  deshabilitado con el motivo a la vista.
- Los tipos que esta versión no sabe calcular (domicilio por kilómetros,
  tintorería por artículo) no se pueden crear ni activar; la pantalla los muestra
  como no disponibles.
- Desactivar no borra: el servicio sale de la captura y las órdenes anteriores
  conservan el precio con el que se cobraron.
- **Tintorería:** cuando el dueño fije precios, cada artículo se crea como
  "Por pieza" con su precio y queda vendible en el acto, sin versión nueva.

### 5.6 Autorizaciones de costura (`/autorizaciones`) — solo Administrador

```
┌──────────────────────────────────────────────┐
│  Costura por autorizar                       │
├──────────────────────────────────────────────┤
│  Folio      Cliente        Monto   Descrip. │
│  000001     María López    $150.00 Ajuste   │
│                                                        [ Autorizar ]
│  000002     Carlos Ruiz     $220.00 Dobladizo│
│                                                        [ Autorizar ]
│                                                        [ Rechazar ]
└──────────────────────────────────────────────┘
```
- Al autorizar: queda registrado quién lo hizo y el monto (auditado). Al rechazar: la orden vuelve al operador para corregir; no se borra la línea.

### 5.7 Usuarios (`/usuarios`) — solo Administrador

```
┌──────────────────────────────────────────────┐
│  Usuarios del sistema                        │
├──────────────────────────────────────────────┤
│  Nombre     Usuario     Rol         Estado   │
│  Op. 1      op.uno      Operador    Activo   │
│  Op. 2      op.dos      Operador    Activo   │
│  Dueño      admin       Administrador Activo │
├──────────────────────────────────────────────┤
│  [ + Nuevo usuario ] [ Editar ] [ Reset     │
│  contraseña ] [ Desactivar ]                 │
│  El último administrador no se puede         │
│  desactivar ni cambiar de rol.               │
└──────────────────────────────────────────────┘
```
- La planchadora no aparece aquí (no tiene usuario; está solo en el catálogo de empleadas para comisiones futuras).

### 5.8 Auditoría (`/auditoria`) — solo Administrador

```
┌──────────────────────────────────────────────┐
│  Auditoría de operaciones                    │
├──────────────────────────────────────────────┤
│  Fecha/Hora      Actor       Entidad  Acción │
│  08/12 09:12     Op. 1       Orden    Creada │
│  08/12 09:45     Dueño       Servicio Precio  │
│                                                        cambiado│
│                                                        [ Verificar cadena ]│
│  Cadena de hash: íntegra                     │
└──────────────────────────────────────────────┘
```
- Filtro por fecha, actor y entidad. Alerta visible si la cadena se rompe.

---

## 6. Estados de pantalla

| Estado | Cuándo aparece | Comportamiento y copy |
|---|---|---|
| **Vacío** | Lista de clientes u órdenes sin resultados | Mensaje amistoso: "No se encontraron órdenes" + botón de acción primaria (Nueva orden / Crear cliente). Nunca tabla en blanco sin explicación. |
| **Cargando** | Guardando orden, imprimiendo, cambiando estado | Indicador "Procesando..." + deshabilitar botón primario para evitar doble envío. Nunca deja la pantalla congelada sin aviso. |
| **Error de validación** | Campo obligatorio vacío, peso bajo el mínimo, costo inválido | Mensaje rojo junto al campo y resumen arriba: "Corrija los campos marcados antes de guardar." |
| **Error de impresora** | Impresión falló | Orden guardada. Mensaje: "La orden se guardó, pero la impresora no respondió." Botones: "Reintentar impresión" y "Reimprimir más tarde". Nunca se duplica el cobro ni la orden. |
| **Sin resultados** | Búsqueda por folio, cliente o teléfono sin coincidencias | "No se encontró ninguna orden con ese folio" + sugerencia de buscar por nombre o teléfono. |
| **Permiso denegado** | Operador entra a ruta de administrador | "No tiene permiso para acceder a esta sección" + botón Volver al panel. |

---

## 7. Copy deck (español)

### Etiquetas de campo
- Usuario / Contraseña
- Cliente / Nombre / Teléfono / Dirección
- Servicio / Variante / Peso (kg) / Cantidad / Cargas
- Subtotal / Total / IVA incluido (solo informativo)
- Folio / Estado / Fecha / Creadora
- Monto / Descripción (para costura)
- Motivo (para cancelación, solo admin)

### Botones
- Iniciar sesión
- Crear cliente nuevo
- Agregar línea
- Vista previa del ticket
- Guardar e imprimir
- Cambiar a EN_PROCESO / Modificar orden / Reimprimir tickets
- Autorizar / Rechazar (costura)
- Nuevo usuario / Editar / Reset contraseña / Desactivar
- Volver / Cancelar

### Mensajes de error
- "Usuario o contraseña incorrectos." (sin diferenciar)
- "Este campo es obligatorio."
- "El mínimo de cobro para lavado es 5 kg."
- "El secado se pesa ya seco y el mínimo de cobro es $75.00."
- "Esta orden tiene costura pendiente de autorización."
- "La impresora no respondió. La orden está guardada."
- "No se encontró ninguna orden con ese folio."
- "No tiene permiso para acceder a esta sección."

### Confirmaciones (solo destructivas)
- "¿Está seguro de que desea cancelar esta orden? Esta acción no se puede deshacer."
- "¿Está seguro de que desea desactivar a este usuario?"
- "¿Está seguro de que desea rechazar esta costura?"

### Textos de ayuda
- "Busque al cliente por nombre o teléfono. Si no existe, créelo aquí."
- "El peso facturable es el mayor entre el peso real y el mínimo del servicio."
- "El folio aparece en las tres copias del ticket: cliente, control interno y canasta."
- "Cada cambio de precio queda registrado con el valor anterior y el nuevo."

### Leyendas del ticket (80 mm, 48 columnas)
- Encabezado: nombre del negocio, dirección, teléfono, lema.
- Copia CLIENTE: folio, fecha, cliente, servicios con precio, total, IVA incluido, leyenda para recoger.
- Copia CONTROL: lo mismo + operador, hora, estado, notas internas y detalle de planchado.
- Copia CANASTA: folio grande, cliente, servicios sin precios, observaciones de lavado, fecha estimada, casilla de entrega.
- Nunca aparece en el ticket: ID interno de base, usuario de sistema, contraseña, costo del negocio, margen, comisión, CFDI, código de barras ni logo.

---

## 8. Teclado (operación sin mouse)

### Atajos globales
| Tecla | Acción |
|---|---|
| F3 | Buscar cliente (foca el buscador de cliente) |
| F10 | Vista previa del ticket |
| F12 | Guardar e imprimir (acción primaria de la pantalla) |
| Esc | Cancelar edición / cerrar diálogo |
| Tab | Avanzar al siguiente campo interactivo |
| Shift + Tab | Retroceder al campo anterior |
| Enter | Confirmar / activar botón con foco |

### Secuencia completa para capturar una orden (sin mouse)
1. Abrir `/ordenes/nueva`. Foco inicial: buscador de cliente.
2. Escribir nombre/teléfono, Enter para seleccionar coincidencia.
3. Si no existe, Tab a "Crear cliente nuevo", Enter, completar nombre (obligatorio), teléfono (obligatorio), dirección (opcional), Enter para guardar.
4. Tab al buscador de servicios, seleccionar servicio, Enter.
5. Elegir variante (si aplica), Tab, escribir peso o cantidad, Enter.
6. Repetir para cada línea.
7. Tab al resumen, revisar total.
8. F10 para vista previa del ticket (opcional).
9. F12 para guardar e imprimir.
10. Leer mensaje de éxito y folio generado.

### Foco inicial por pantalla
- `/login`: campo Usuario.
- `/ordenes/nueva`: buscador de cliente.
- `/ordenes/{folio}`: botón Cambiar a EN_PROCESO (o Volver si solo lectura).
- `/catalogo`, `/usuarios`, `/autorizaciones`, `/auditoria`: botón de acción primaria (Nuevo servicio / Nuevo usuario / etc.).
- `/`: botón Nueva orden.

---

## 9. Accesibilidad

- **Contraste AA:** texto base y estados con relación ≥ 4.5:1 contra el fondo. El rojo de error nunca es el único portador de significado; se acompaña de ícono y texto.
- **Foco visible:** anillo o borde marcado en el elemento con foco, en todo momento, navegando solo con teclado.
- **Lectores de pantalla:** etiquetas asociadas a cada campo (`for`/`id`), botones con texto descriptivo (no solo íconos), estados anunciados (cargando, error, éxito).
- **No depender solo del color:** los estados (error, éxito, advertencia) usan texto, ícono y color a la vez.
- **Mensajes junto al campo:** el error de validación aparece físicamente bajo el campo infractor y se anuncia al lector de pantalla.
- **Tamaño de objetivo táctil:** botones y campos activables ≥ 44 px de alto/ancho.
- **Fuente legible:** base ≥ 16 px, sin justificación forzada, interlineado cómodo.
- **Idioma:** `lang="es-MX"` en todas las pantallas.

---

## 10. Ticket de 80 mm (48 columnas)

### Jerarquía visual por línea
```
LIMPIO & LISO
Lavanderia
Calle Ejemplo #000
Tel. 000 000 0000
Nosotros lo hacemos por ti
------------------------------------------------
FOLIO: LAV-2026-000001
Fecha: 08/12/2026 09:12
Cliente: Maria Lopez Garcia
------------------------------------------------
1 Lavado de ropa                6.2 kg   $124.00
2 Planchado normal              2 pzas    $30.00
------------------------------------------------
IVA incluido 16%: $21.24 (informativo)
TOTAL                                    $154.00
------------------------------------------------
Gracias por preferirnos.
Recoja su ropa presentando este ticket.
```

### Qué se destaca en cada copia
| Copia | Qué destaca |
|---|---|
| **CLIENTE** | Precios, total, folio grande, leyenda de recolección. Es la que se entrega al cliente. |
| **CONTROL** | Todo lo del cliente + operador, hora, estado, notas internas, detalle de planchado (piezas normal/grande/extra-grande) para control de comisión futura. |
| **CANASTA** | Folio muy grande, cliente, servicios **sin precios**, observaciones de lavado, fecha estimada, casilla de marca de entrega. Va con la ropa. |

### Qué nunca debe aparecer en el ticket
ID interno de base, timestamps de auditoría, hash, nombres de tablas, costos del negocio, márgenes, comisiones de empleadas, datos de tarjetas, CFDI, código de barras, logo, dirección IP, versión del software.

---

## 11. Riesgos de usabilidad y mitigaciones

| Riesgo | Mitigación UX |
|---|---|
| Cobrar el mínimo de 5 kg sin que parezca un error | Mostrar siempre "Peso facturable: 5 kg (mínimo)" y subtotal calculado. Aviso sutil: "Se aplica el mínimo de 5 kg para lavado." |
| Secado 3 kg da $45 pero se cobra $75 | Mensaje claro: "Secado: mínimo de cobro $75.00 (5 kg × $15.00)." |
| Costura bloquea la orden y el operador no sabe por qué | Aviso visible en la orden y en la lista: "Costura pendiente de autorización del administrador." Botón para ir a la cola de autorizaciones (admin). |
| Doble clic al guardar duplica la orden | Botón deshabilitado tras el primer clic hasta recibir respuesta; idempotencia en el servidor. |
| Impresora falla y el usuario cree que la orden no se guardó | Mensaje explícito: "La orden se guardó. La impresión falló; puede reimprimir." |
| Cancelar una orden sin darse cuenta | Confirmación obligatoria + motivo (solo admin). El botón de cancelar es secundario y menos visual. |
| Confundir folio con ID interno | Solo se muestra el folio `LAV-AAAA-000001`; ningún otro identificador es visible. |
| Operadora olvida el paso tras una interrupción | Vista permanente del cliente seleccionado, líneas agregadas y total acumulado en la misma página. |
| Pantallas muy densas para el mostrador | Una acción primaria por pantalla; información secundaria colapsable o en pantallas separadas. |

---

## 12. Decisiones UX y ambigüedades para el Architect

**Cinco decisiones de UX más importantes:**

1. **Una sola página para capturar orden** (no asistente multipaso), con cliente, líneas, peso/cargas y total visibles simultáneamente, por el entorno de mostrador con interrupciones.
2. **Folio como único identificador visible** al usuario; ningún ID interno, timestamp ni nombre de tabla se expone en pantalla ni ticket.
3. **Confirmaciones solo para acciones destructivas** (cancelar, desactivar usuario, rechazar costura); guardar y cambiar de estado no requieren confirmación.
4. **Teclado primero con atajos F3/F10/F12/Esc** y foco visible en todo el ciclo, dado el uso con guantes y sin ratón confiable.
5. **Ticket 80 mm (48 columnas) con tres copias diferenciadas** (cliente con precios, control con detalle interno, canasta sin precios), nunca con costo de negocio ni comisión.

**Ambigüedades que debe resolver el Architect:**

- En Fase 1 las columnas `anticipo_centavos`, `saldo_centavos`, `ahorro_promocion_centavos` y `domicilio_centavos` existen con valor 0. **¿Se muestran en pantalla como "solo lectura informativa" ($0.00) o se ocultan hasta Fase 2?** Mostrarlas podría confundir; ocultarlas deja la UI vacía de campos que el copy deck menciona.
- **Estado ENTREGADA:** la guarda `saldo = 0` la hace inalcanzable hasta Fase 2. **¿Se muestra el botón deshabilitado en el detalle o se omite por completo en Fase 1?**
- **Costura sin autorizar:** **¿qué acciones permite el operador sobre la orden mientras exista una línea sin autorizar?** Puede guardar en RECIBIDA, pero ¿puede editar otras líneas, imprimir vista previa o buscar cliente?
- **Modelo de impresora:** resuelto el ancho (**80 mm, 48 columnas**, ADR-050); el modelo y la interfaz siguen por confirmar. El diseño ASCII asume 48 columnas y CP858, y el ancho es configuración, no una constante.
- **Último administrador:** no se puede desactivar ni cambiar de rol. **¿qué se muestra en pantalla de usuarios cuando solo queda un admin y se intenta desactivarlo?** (Mensaje de permiso denegado con explicación.)
