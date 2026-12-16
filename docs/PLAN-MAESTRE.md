# Plan Maestro — Lava-Control

**Estado:** Borrador para aprobación. No hay implementación aprobada todavía.
**Versión:** 0.9 — cierre de precios (séptima ronda), costeo por carga y manejo de tarjetas.
**Fecha:** 2026-12-06
**Ámbito:** Sistema de gestión para Limpio & Liso Lavandería, local-first, una sola PC.

---

## 1. Ficha del proyecto

| Dato | Definición |
|---|---|
| Nombre | Lava-Control |
| Negocio | Limpio & Liso Lavandería |
| Dirección | Calle Ejemplo #000 |
| Teléfono | 000 000 0000 |
| Lema | "Nosotros lo hacemos por ti" |
| Giro | Lavandería: recepción, servicios, cobro, entrega y control de dinero |
| Modalidad | 100% local; **sin internet en la v1**; remoto y nube en fase posterior |
| Equipo | Intel i5 4.ª gen, 8 GB RAM DDR3, SSD 250 GB, Windows 11 |
| Usuarios | Operador, Administrador, Soporte; consulta remota en fase posterior |
| Empleadas | Operadora 1 y Operadora 2 con cuenta propia (rol Operador); **la planchadora** solo plancha, no accede al sistema y se le paga por pieza. El administrador puede agregar, desactivar y resetear usuarios |
| Comisión planchado | **$5 normal / $10 grande / $30 extra-grande**; **pago diario**; redondeo hacia arriba a pesos |
| Secado | Se pesa **ya seco**; **$15/kg**; **mínimo de cobro $75** (5 kg) |
| Lavado | Mínimo **5 kg por carga**; el costo se calcula por **carga**, no solo por kilo |
| Gas | Sin medidor; se registra cada **llenado** con cantidad y monto del ticket; **solo secadoras** |
| Renta | **$4,000 MXN mensuales** (costo fijo) |
| Internet | **$350 MXN mensuales** (costo fijo) |
| Sueldos | **Sueldo semanal solo para Operadora 1 y Operadora 2**; la planchadora solo cobra planchado por pieza |
| Moneda | MXN |
| Impuestos | IVA 16% incluido en precios; ticket simple, sin CFDI; facturación ocasional desde la app del SAT |
| Impresora | Térmica **80 mm** (ESC/POS, 48 columnas); modelo por confirmar (Epson TM-T20IVL-002 en evaluación) |
| Promoción | Miércoles: $18/kg en lavado de ropa, solo con pago total anticipado en efectivo o transferencia |
| Domicilio | Calculado por distancia (km de Google Maps); factor 4, 8 km/l, $24/l y **35% de mantenimiento**; sin zonas; **mínimo de cobro $30** |
| Tarjetas | Se registran gastos con **tarjeta de crédito/débito** y **pagos a la tarjeta**; la utilidad neta se calcula aparte del flujo de efectivo |
| Respaldo | Diario automático; recaptura desde tickets impresos si hay pérdida |
| Consulta remota | **Fase posterior**; reportes de solo lectura; sin exponer la base operativa |
| Fuente de verdad | Este documento. Todo cambio de alcance o arquitectura se registra como ADR |

### 1.1 Estado actual del repositorio (importante)

**Actualizado 2026-12-06 — Fase 0 completada.** El esqueleto anterior fue saneado y hoy el baseline cumple este plan:

- Java **25** vía toolchain de Gradle, Spring Boot **4.2.0** estable. Sin Modulith, sin Lombok, sin `spring-boot-docker-compose` y sin `compose.yaml`.
- Proyecto `lava-control`, paquete base `com.lavacontrol`.
- Dependencias: web, Thymeleaf, Security, Validation, JDBC, Actuator y `sqlite-jdbc`.
- SQLite en WAL, `synchronous=FULL`, `foreign_keys=on`, `busy_timeout=5000` y pool de una conexión.
- El servidor escucha **solo en `127.0.0.1`** (ADR-031). Verificado: la IP de LAN no conecta.
- `.\gradlew.bat test` y `bootJar` pasan; la aplicación arranca y `/login` responde 200.

Estado anterior (histórico, ya corregido): `build.gradle.kts` pedía Java 27 y Modulith M1; el paquete era `lyl.robotina`; no había driver de base de datos ni web; `compose.yaml` vacío impedía arrancar.

**Decisión:** se construye sobre este baseline. Todo cambio posterior de toolchain, persistencia o topología exige un ADR.

---

## 2. Objetivo y alcance

### 2.1 Objetivo

Controlar el ciclo completo de una orden de lavandería —recepción, servicios, cobro, entrega— y el dinero del establecimiento: ingresos, gastos operativos, pagos a proveedores, comisiones y sueldos, caja y arqueo, gastos con tarjeta y pagos a la tarjeta, con utilidad neta mensual. Operación local, tickets impresos por triplicado y respaldo diario.

### 2.2 Alcance del MVP

Incluido:

- Inicio de sesión y roles; cada empleada que maneja caja con su propia cuenta.
- Clientes habituales y nuevos.
- Catálogo de servicios, variantes y precios administrable, con historial de cambios.
- Promoción de miércoles y calculadora de domicilio por kilómetros.
- Captura de orden con cálculo automático.
- Ticket térmico de 80 mm, tres copias.
- Pagos de clientes: efectivo, tarjeta y transferencia; anticipo y saldo.
- Entrega de órdenes.
- Pagos a proveedores con recibo firmado cuando son en efectivo.
- Pagos a empleadas: **sueldo semanal** (Operadora 1 y Operadora 2) y **comisión diaria** por planchado (incluida la planchadora); retiro de efectivo del administrador.
- Gastos operativos del negocio: luz, agua, gas, renta, internet, limpieza, agua embotellada, bolsas, refacciones y otros.
- **Gastos pagados con tarjeta de crédito o débito** y **pagos a la tarjeta de crédito**, sin contarlos dos veces.
- Compra de productos de limpieza con cantidad, unidad y costo; historial por producto.
- Costo por **carga** y por kilo, con agua, gas, luz y productos de limpieza.
- Márgenes, punto de equilibrio en cargas y simulador de precios (sin optimización automática en el MVP).
- **Utilidad neta mensual** separada del flujo de efectivo y del saldo de tarjetas.
- Turnos de caja y arqueo.
- Cancelaciones y devoluciones con autorización.
- Costura con precio variable autorizado por el administrador.
- Reportes diarios, semanales y mensuales; exportación CSV.
- Auditoría de operaciones y movimientos de dinero.
- Respaldo diario local y restauración documentada.
- Impresora simulada que genera PDF para pruebas y contingencia.
- Instalador para Windows y arranque automático; **sin internet en la v1**.

Fuera del MVP (fases posteriores, salvo que se apruebe lo contrario):

- Inventario de insumos y almacén (solo se registran compras, no existencias).
- **Tintorería** (no se ofrece por ahora; se agregará en el futuro).
- Catálogo fijo de costura (está disponible, pero el precio se captura por trabajo).
- Facturación fiscal (CFDI).
- Cuentas de crédito a clientes.
- Entregas parciales.
- Sucursales múltiples.
- Programas de lealtad, cupones y promociones distintas a la promoción de miércoles.
- Notificaciones por WhatsApp/SMS.
- Integración con terminal bancaria (solo se registra la referencia).
- Aplicación móvil.
- Sincronización en tiempo real con la nube.
- Consulta remota y respaldo en nube (fase posterior; la v1 es 100% local).
- Optimización automática de precios por elasticidad (fase posterior; en el MVP solo márgenes y punto de equilibrio).
- Nómina completa; solo comisiones y pagos registrados manualmente.

---

## 3. Actores y permisos

### 3.1 Roles

| Rol | Propósito | Restricciones clave |
|---|---|---|
| **Operador** | Empleada con cuenta propia: recibe, cobra, entrega, registra pagos a proveedores y responde por su caja hasta el corte | No cambia precios ni promociones, no cancela órdenes, no administra usuarios, no captura gastos operativos ni ve comisiones ajenas |
| **Administrador** | Dueño o encargado: configura catálogo, precios, usuarios, captura gastos operativos, retira efectivo y autoriza excepciones | No borra movimientos financieros; corrige con reversos auditados |
| **Soporte** | Técnico: diagnostica, respalda y restaura | Sin acceso a precios, pagos, saldos, comisiones ni PII; restauración con aprobación |
| **Consulta remota** | Perfil de solo lectura para el dueño fuera del local; **fase posterior, no en la v1** | Solo reportes; sin escritura; sesión y accesos auditados |

> Se mantienen los tres roles de negocio. "Consulta remota" es un perfil funcional restringido que se implementará cuando el negocio tenga internet; no forma parte de la v1.

### 3.2 Matriz de permisos

| Acción | Operador | Administrador | Soporte | Consulta remota |
|---|---:|---:|---:|---:|
| Crear orden | Sí | Sí | No | No |
| Cobrar / registrar pago | Sí | Sí | No | No |
| Configurar promociones y precios | No | Sí | No | No |
| Aplicar promoción automática | Sí (si cumple regla) | Sí | No | No |
| Cancelar / devolver | Solicita | Autoriza | No | No |
| Entregar orden | Sí | Sí | No | No |
| Ver precios y costos | Sí (solo venta) | Sí | No | Reportes agregados |
| Administrar catálogo | No | Sí | No | No |
| Administrar usuarios (alta, baja, reset) | No | Sí | No | No |
| Registrar pago a proveedor | Sí | Sí | No | No |
| Capturar gasto operativo (luz, agua, gas, renta, internet, limpieza) | No | Sí | No | No |
| Elegir método de pago del gasto (efectivo, tarjeta, transferencia) | No | Sí | No | No |
| Administrar tarjetas y registrar pagos a tarjeta | No | Sí | No | No |
| Registrar compra de insumos (cantidad y costo) | No | Sí | No | No |
| Registrar pago a empleada | Sí (comisión) | Sí | No | No |
| Retirar efectivo de caja (administrador) | No | Sí | No | No |
| Ver costo por lavado y márgenes | No | Sí | No | No |
| Calcular comisión | Sí | Sí | No | No |
| Ver sus propias comisiones | Sí | Sí | No | No |
| Ver comisiones de todas | No | Sí | No | No |
| Pagar comisión | Solicita | Autoriza | No | No |
| Abrir / cerrar su turno | Sí | Sí | No | No |
| Revisar / autorizar diferencias de caja | No | Sí | No | No |
| Reportes financieros | Su turno | Todos | No | Solo lectura |
| Diagnóstico, logs, respaldo | No | Configura | Sí | No |
| Restaurar base | No | Aprueba | Ejecuta | No |

---

## 4. Glosario

- **Orden:** registro de un servicio solicitado por un cliente. Tiene folio, ítems, total, pagos y estado.
- **Ítem:** línea de la orden (servicio + variante + cantidad/peso + precio).
- **Variante:** presentación del servicio (tamaño, pieza normal/grande, etc.).
- **Peso facturable:** el mayor entre el peso real y el mínimo del servicio (5 kg en lavado y express). En secado se pesa **ya seco** y se aplica un **mínimo de cobro de $75**.
- **Anticipo:** pago parcial al recibir la orden.
- **Saldo:** total menos pagos y devoluciones.
- **Carga:** una carga de máquina (lavadora o secadora). Consume agua y luz casi igual con 1 kg que con 5 kg; por eso se cobra un mínimo de 5 kg y el costo se mide por carga. Una carga puede llevar de 1 a 10 kg.
- **Comisión ("servicio delegado"):** pago **diario** a la empleada por cada pieza de planchado: **$5 normal, $10 grande, $30 extra-grande**; el total del día se redondea hacia arriba a pesos sin centavos.
- **Sueldo:** pago **semanal** fijo **solo para Operadora 1 y Operadora 2**, independiente de las piezas planchadas.
- **Promoción de miércoles:** lavado de ropa a $18/kg, aplicable solo si la nota se paga completa al momento de recibirla, en efectivo o transferencia.
- **Domicilio por distancia:** costo calculado con los kilómetros de ida desde Google Maps, multiplicados por 4 (recoger y entregar, ida y vuelta), convertidos a gasolina y con **35% de mantenimiento**.
- **Pieza grande:** prenda que se plancha y se paga al doble de la normal (p. ej. abrigo).
- **Pieza extra-grande:** prenda difícil de planchar (sotanas, vestidos muy largos o grandes, manteles); se cobra **$60** y se comisionan **$30**, como precio fijo, no como múltiplo.
- **Turno de caja:** periodo con fondo inicial, movimientos y cierre con arqueo.
- **Arqueo:** conteo físico de efectivo contra el esperado; la diferencia se registra, no se borra.
- **Copia:** cada una de las tres impresiones de un ticket: cliente, control interno y canasta.
- **Reimpresión:** nueva impresión de una copia existente, marcada y auditada; no genera cobro.
- **Ropa no reclamada:** prendas de una orden cancelada o abandonada; se conservan **1 mes** y después se donan.
- **Gasto operativo:** costo del negocio (luz, agua, gas, renta, limpieza, bolsas, refacciones). Se registra con categoría, fecha, monto y método de pago.
- **Insumo:** producto que se compra para operar (jabón, suavizante, cloro, pinol). Se registra la compra con cantidad, unidad y costo; **no** se lleva inventario en la v1.
- **Retiro del administrador:** salida de efectivo de la caja a favor del dueño. **No es gasto**; se reporta aparte del resultado del negocio.
- **Tarjeta de crédito:** medio de pago del negocio; el gasto se reconoce al comprar y aumenta el **saldo de la tarjeta**. El pago posterior a la tarjeta **no es un gasto nuevo**.
- **Tarjeta de débito:** medio de pago que descuenta del banco al comprar; es gasto en el momento y **no afecta la caja**.
- **Pago a tarjeta:** salida de efectivo o banco para liquidar la tarjeta de crédito; **no es gasto**; reduce el saldo de la tarjeta.
- **Utilidad neta:** ingresos − todos los gastos (efectivo, tarjeta, transferencia) − comisiones − sueldos. No depende de cuándo se pague la tarjeta.
- **Flujo de efectivo:** entradas y salidas de **efectivo** de la caja; incluye los pagos a tarjeta hechos en efectivo, pero no las compras con tarjeta.
- **Saldo de tarjeta:** cargos con tarjeta de crédito − pagos a la tarjeta; es una **deuda**, no un gasto del mes.
- **Costo por carga:** costo fijo de una carga (agua + luz asignada) más el costo variable de limpieza por kilo. Se calcula con los datos del periodo y cambia según el tamaño de la carga.
- **Costo fijo:** gasto que no depende de las cargas (renta, sueldos, internet). No se prorratea por carga; se usa para el punto de equilibrio.
- **Margen de contribución:** ingreso de una carga menos su costo variable; es lo que aporta para cubrir los costos fijos.
- **Punto de equilibrio:** número de cargas o ventas necesarias para cubrir los costos fijos con el margen de contribución.
- **Recaptura:** reconstrucción de datos desde tickets impresos tras una pérdida.

---

## 5. Reglas de negocio

### 5.1 Catálogo de servicios

Cada servicio define un **tipo de cálculo**; el administrador puede agregar servicios nuevos sin cambiar código.

| Tipo | Servicios | Regla |
|---|---|---|
| `POR_KG` | Lavado de ropa, lavado express, secado | Precio por kg; mínimo configurable. Lavado y express: mínimo 5 kg. Secado: se pesa **ya seco**, $15/kg, mínimo de cobro $75 |
| `POR_TAMANO` | Edredón, edrecolcha, cobertor | Precio fijo según individual / matrimonial / kingsize |
| `POR_PIEZA` | Tenis, chamarra, almohadas chica/grande, tapetes pequeños, mochilas | Precio fijo por pieza |
| `POR_PIEZA_GRANDE` | Planchado | Precio por pieza; pieza grande (p. ej. vestido) se cobra doble |
| `POR_ARTICULO` | — (reservado) | Existe en el esquema pero **no se activa**: tintorería se modela como `POR_PIEZA` (ADR-046) |
| `PRECIO_VARIABLE` | Costura | El operador captura el precio del trabajo; requiere autorización del administrador |
| `DOMICILIO_KM` | Servicio a domicilio | Calculado con la distancia de ida y la fórmula configurable; no usa zonas |

#### 5.1.1 Servicios iniciales

| Servicio | Tipo | Variantes / nota |
|---|---|---|
| Lavado de ropa | `POR_KG` | Mínimo 5 kg; elegible para promoción de miércoles |
| Lavado express | `POR_KG` | Mínimo 5 kg; precio mayor; no elegible para promoción por defecto |
| Edredón | `POR_TAMANO` | Individual, matrimonial, kingsize |
| Edrecolcha | `POR_TAMANO` | Individual, matrimonial, kingsize |
| Cobertor | `POR_TAMANO` | Individual, matrimonial, kingsize |
| Tenis | `POR_PIEZA` | — |
| Chamarra | `POR_PIEZA` | — |
| Almohadas | `POR_PIEZA` | Chica, grande |
| Tapetes pequeños | `POR_PIEZA` | — |
| Mochilas | `POR_PIEZA` | — |
| Planchado | `POR_PIEZA_GRANDE` | **Normal $15 cliente / $5 comisión**; **grande $30 / $10**; **extra-grande $60 / $30** (precio fijo, no múltiplo: sotanas, vestidos largos o grandes, manteles) |
| Secado | `POR_KG` | Se pesa ya seco; $15/kg; mínimo de cobro $75 |
| Costura | `PRECIO_VARIABLE` | Disponible; sin catálogo fijo; precio capturado y autorizado por el administrador |
| Servicio a domicilio | `DOMICILIO_KM` | Calculado por distancia; mínimo $30; una vez por orden. **No se ofrece en Fase 1**: la fila queda en el catálogo, desactivada, hasta que exista la calculadora |

Reglas transversales:

- Cada ítem guarda **snapshot** de nombre, variante, precio unitario, multiplicador y metadata de cálculo. Cambiar precios después no altera órdenes históricas.
- El operador no edita precios. Solo selecciona servicio, variante y cantidad/peso.
- **Costura:** disponible; el operador captura el precio del trabajo y el administrador lo autoriza; el precio y la autorización quedan auditados. No hay catálogo fijo.
- **Tintorería:** **no se ofrece todavía.** Se modela como servicios `POR_PIEZA`
  (un artículo por servicio, variante única); el administrador los agrega desde
  el catálogo cuando defina sus precios, **sin cambio de código ni versión
  nueva** (ADR-046).
- Servicios y variantes tienen estado activo/inactivo; no se borran si tienen historial.
- **Regla de venta:** un servicio se ofrece en la captura solo si está activo
  **y** tiene precio: al menos una variante activa con precio mayor que cero, o
  es `PRECIO_VARIABLE` (costura). Un servicio sin precio queda como **borrador**
  en el catálogo y no aparece para el operador (ADR-046).
- **Tipos no implementados:** `DOMICILIO_KM` y `POR_ARTICULO` no se pueden
  activar desde la interfaz; el catálogo los muestra como no disponibles con el
  motivo, para que nadie venda algo que el sistema no sabe calcular.
- El mínimo de 5 kg aplica a lavado normal y express. El secado tiene un **mínimo de cobro de $75** sobre el peso seco: `subtotal = max(75, peso_seco_kg × 15)`.
- El planchado se modela con variantes: **normal** ($15 cliente / $5 comisión), **grande** ($30 / $10) y **extra-grande** ($60 / $30, precio fijo para sotanas, vestidos largos/grandes y manteles).
- El cargo a domicilio se aplica una vez por orden, no por ítem.
- No hay descuentos manuales. Solo existe la promoción automática de miércoles.
- **Interfaz de administrador:** puede crear/editar servicios, variantes, precios, promoción, parámetros de domicilio y tarifa de comisión. Cada cambio queda auditado con valor anterior/nuevo y aplica solo a órdenes nuevas; el operador no puede modificar precios.
- El precio de comisión por pieza (normal/grande/extra-grande) es un parámetro administrable; los valores vigentes están en la lista de precios y el histórico se conserva en cada comisión causada.

#### 5.1.2 Promoción de miércoles

- Aplica **solo los miércoles**, en zona horaria `America/Mexico_City`.
- Aplica **solo a líneas de lavado por kilo** (no express, no secado, no piezas, salvo que el administrador lo configure explícitamente).
- Exige **pago total de la nota al momento de recibirla**, en **efectivo o transferencia**. Si hay anticipo parcial, se paga después o se paga con tarjeta, se cobra precio normal.
- El administrador configura el **precio promocional por kg** (valor actual: **$18/kg**, modificable cuando lo requiera), el día y si la promoción está activa.
- El ahorro se calcula por línea: `(precioNormalKg − precioPromoKg) × pesoFacturable`.
- Las líneas no elegibles se cobran a precio normal.
- Si la orden se cancela o se devuelve, se reembolsa lo efectivamente pagado; la promoción no genera deuda ni saldo a favor.
- Una vez pagada por completo, la orden se bloquea para agregar servicios; si el cliente agrega algo, se crea una orden nueva.
- La promoción aplicada queda registrada en la orden y en el ticket, con el ahorro visible.

#### 5.1.3 Calculadora de domicilio

No hay zonas. El costo de entrega se calcula a partir de la **distancia de ida** que el operador consulta en Google Maps (km) y una fórmula con parámetros que administra el administrador:

```
viaje_km   = km_ida × factor_viaje          (el modo elegido pone el factor: 4 = recoger y entregar, ida y vuelta; 2 = solo entrega —ADR-056)
litros     = viaje_km / rendimiento_km_l    (rendimiento_km_l = 8 km/l)
gasolina   = litros × precio_litro          (precio_litro = $24.00)
costo      = gasolina × (1 + margen_mantenimiento)   (margen = 35%)
domicilio  = max(minimo_centavos, redondear_hacia_arriba_a_peso(costo))   (mínimo = $30.00)
```

- La pantalla recibe **km de ida** y muestra el desglose: km recorridos, litros, gasolina, mantenimiento y total.
- El operador puede ajustar los km; no puede cambiar la fórmula ni el precio del litro.
- El resultado se guarda como **snapshot** del cálculo en la orden (km, parámetros usados y total), de modo que un cambio posterior de gasolina no altera órdenes históricas.
- Parámetros administrables: `rendimiento_km_l`, `precio_litro`, `margen_mantenimiento`, redondeo y **mínimo de cobro ($30 por defecto)**. El `factor_viaje` no se administra: lo pone el **modo de entrega** elegido en el panel —4 recoger y entregar, 2 solo entrega— y viaja en el snapshot de la orden (ADR-056).
- **Mínimo de cobro:** ninguna entrega a domicilio se cobra por menos de **$30.00**, aunque el cálculo dé menos. Ejemplo: 1 km de ida → 4 km / 8 = 0.5 l × $24 × 1.35 = $16.20 → se cobran **$30.00**.
- El cargo se aplica una vez por orden, no por ítem.
- Si el cliente recoge en el local, no se cobra domicilio.

### 5.2 Cálculo del total

1. **Ítem por kg:** `pesoFacturable = max(pesoReal, minimo)`; `subtotal = redondear(pesoFacturable × precioPorKg / 1000)`. Para lavado/express, mínimo = 5,000 g. Para **secado**, el peso se toma **ya seco** y se cobra `max($75, peso_seco_kg × $15)`; el mínimo es un monto de cobro, no un peso.
2. **Ítem por pieza/tamaño:** `subtotal = precioUnitario × cantidad × multiplicador`.
3. **Subtotal de orden:** suma de ítems.
4. **Promoción:** si la orden cumple la regla de miércoles y pago total anticipado, `ahorroPromocion = Σ (precioNormalKg − precioPromoKg) × pesoFacturable` de las líneas elegibles. No hay descuento manual.
5. **Domicilio:** si la orden se entrega a domicilio, `domicilio = max(3000, redondear_hacia_arriba((km_ida × factor / rendimiento) × precio_litro × (1 + margen)))`; se aplica una vez por orden. Si el cliente recoge en el local, `domicilio = 0`.
6. **Total:** `subtotal − ahorroPromocion + domicilio`.
7. **IVA incluido:** `iva = redondear(total − total / 1.16)`; `subtotalSinIva = total − iva`. El ticket muestra "IVA incluido".
8. **Saldo:** `total − pagos + devoluciones`.
9. **Redondeo:** a centavos, mitad hacia arriba. Todo el dinero se guarda en **centavos enteros**; nunca `float`/`double`.
10. **Peso:** se guarda en gramos enteros para evitar decimales flotantes.

Ejemplos ilustrativos con los precios vigentes de `docs/LISTA-DE-PRECIOS.md`:

| Caso | Cálculo | Total |
|---|---|---:|
| Lavado 6.4 kg a $20/kg | 6.4 × 20 | $128.00 |
| Lavado 3 kg a $20/kg | mínimo 5 kg × 20 | $100.00 |
| Secado 3 kg seco a $15/kg | 3 × 15 = 45; aplica mínimo | $75.00 |
| Secado 6.5 kg seco a $15/kg | 6.5 × 15 | $97.50 |
| Express 6 kg a $30/kg | 6 × 30 | $180.00 |
| Planchado 2 normales ($15) + 1 extra-grande ($60) | 2×15 + 1×60 | $90.00 |
| Miércoles: 6.4 kg a $18/kg (normal $20), pago total anticipado | 6.4 × 18; ahorro 6.4 × 2 | $115.20 (ahorro $12.80) |
| Domicilio: 5 km de ida | (5×4/8) × 24 × 1.35 = 81 | $81.00 |
| Domicilio: 1 km de ida | (1×4/8) × 24 × 1.35 = 16.20; aplica mínimo | $30.00 |
| Lavado $128 + domicilio 5 km, IVA incluido | total 209; IVA = 209 − 209/1.16 | $28.83 |

### 5.3 Estados de la orden

```
RECIBIDA ──> EN_PROCESO ──> LISTA ──> ENTREGADA
   │             │            │
   └─────────────┴────────────┴──> CANCELADA
LISTA ──(reproceso autorizado)──> EN_PROCESO
```

| Transición | Quién | Condición |
|---|---|---|
| RECIBIDA → EN_PROCESO | Operador | — |
| EN_PROCESO → LISTA | Operador | Todos los ítems terminados |
| LISTA → ENTREGADA | Operador | Saldo = 0 |
| LISTA → EN_PROCESO | Administrador | Reproceso; se conserva historial |
| RECIBIDA/EN_PROCESO/LISTA → CANCELADA | Administrador | Motivo y **aprobación explícita del administrador**; devolución si hay pagos |
| ENTREGADA → * | Nadie | No se reabre; un reproceso genera orden nueva vinculada |

Reglas:

- La entrega es por orden completa en el MVP. Entregas parciales quedan fuera.
- No se entrega con saldo pendiente. Si el cliente no paga, la orden permanece LISTA.
- Una orden cancelada no se borra; se conserva con su historial y movimientos reversados.
- **Toda cancelación requiere aprobación del administrador**, incluso si la solicita el operador. Se registra motivo y, si hubo pagos, la devolución correspondiente para cuadrar la caja.
- Motivos típicos: cliente fallecido, ropa no reclamada, error de captura, servicio imposible. El sistema los ofrece como catálogo y permite texto libre.
- Si el cliente falleció o nunca recogió la ropa, la cancelación se aprueba por el administrador. **La ropa se guarda 1 mes; después se dona.** El sistema registra la fecha de la decisión y el destino (donación), no gestiona inventario de ropa abandonada.
- Si la orden se cancela **después de planchar**, la comisión de planchado se paga de todos modos a quien planchó.
- El estado de pago es derivado: PENDIENTE, PARCIAL o PAGADA; no sustituye al estado de la orden.

### 5.4 Pagos de clientes

- Métodos: efectivo, tarjeta, transferencia.
- Tarjeta y transferencia registran referencia; no se integran con la terminal.
- Anticipo al recibir; saldo al entregar.
- No hay crédito en el MVP.
- El pago total al recibir es requisito para la promoción de miércoles; un anticipo parcial o el pago posterior se cobran a precio normal.
- Una orden pagada al 100% se bloquea para agregar servicios; si el cliente agrega algo, se crea una orden nueva.
- No hay descuentos manuales; la promoción se calcula automáticamente con las reglas del catálogo.
- Cada pago es inmutable. Una corrección se hace con un pago de reverso ligado al original y motivo.
- Un pago en efectivo afecta el turno de caja; tarjeta y transferencia se registran para conciliación, pero no modifican el efectivo esperado.
- Doble clic o doble envío no debe duplicar el cobro: la captura usa clave de idempotencia.

### 5.5 Pagos a proveedores

- **No se vinculan a tickets ni a órdenes.** Son gastos del negocio: agua embotellada, bolsas, refacciones, reparaciones, insumos y similares.
- Registro: proveedor o beneficiario, fecha, concepto, monto, método, referencia/comprobante y categoría.
- Categorías iniciales: agua, bolsas, refacciones, reparaciones, insumos, otros.
- El proveedor puede elegirse de un catálogo simple o capturarse como texto libre; no se requiere alta formal.
- Pago en efectivo sale de la caja y afecta el turno; transferencia no.
- **Comprobante obligatorio en efectivo:** cada retiro se respalda con dos documentos: (1) el **recibo interno** impreso por el sistema con concepto, monto y fecha, **firmado por el proveedor**, y (2) el **ticket o comprobante del proveedor**. La firma en papel es el respaldo del gasto; el sistema registra que el recibo se imprimió.
- **No hay límite de efectivo** ni umbral de autorización: el control es el recibo firmado y el ticket del proveedor. El administrador puede revisar cualquier pago desde el reporte de caja.
- No se borran; se reversan con motivo.
- No hay inventario ni control de almacén en el MVP.

### 5.6 Comisiones y sueldos ("servicios delegados")

> Aclaración del dueño: "servicios delegados" significa **pagos a las empleadas por planchado**, no pagos a proveedores.

**Dos conceptos de pago, separados:**

| Concepto | Periodicidad | Regla |
|---|---|---|
| **Sueldo** | Semanal | Monto fijo **solo para Operadora 1 y Operadora 2**; lo captura el administrador |
| **Comisión de planchado** | **Diaria** | Por pieza planchada; se paga al terminar el día, **aunque la nota del cliente todavía no esté pagada**. Aplica a las tres empleadas |

- Solo comisiona el **planchado**. Los demás servicios no generan comisión en el MVP.
- La comisión es un **monto por pieza**: **normal $5.00**, **grande $10.00** y **extra-grande $30.00**. Los valores vigentes están en `docs/LISTA-DE-PRECIOS.md`.
- **Pieza extra-grande:** es un **precio fijo** para prendas difíciles de planchar (sotanas, vestidos muy largos o grandes, manteles). Se cobra **$60** al cliente y se comisionan **$30**. **No es un múltiplo** de la normal.
- **La planchadora** solo cobra planchado por pieza: **no tiene sueldo semanal, no opera la caja y no requiere usuario**.
- **Redondeo:** el total de la comisión del día se redondea **hacia arriba a pesos sin centavos**.
- Cada línea de planchado se asigna a una o más empleadas, con la **cantidad de piezas** que hizo cada una. La suma de piezas asignadas debe ser igual a la cantidad de la línea. Esto permite repartir una nota entre varias empleadas.
- La comisión se **causa cuando el trabajo de planchado queda terminado** (`planchado_trabajo` en TERMINADO), aunque la orden todavía no pase a LISTA por otros servicios, y no cuando el cliente recoge. Si la orden se cancela antes de planchar, no hay comisión. **Si se cancela después de planchar, la comisión se paga sí o sí** a quien planchó, porque el trabajo ya se hizo.
- **La planchadora:** solo plancha y **no accede al sistema**; se registra en el catálogo de empleadas sin usuario y se le paga **solo por las piezas** que se le asignen. No tiene sueldo semanal. Operadora 1 y Operadora 2 sí tienen cuenta porque manejan caja y reciben sueldo semanal.
- **Liquidación de comisiones:** **diaria**, al cierre del día, por las piezas terminadas, **sin esperar el pago del cliente**. Cada empleada ve sus piezas y su monto del día; la planchadora sin cuenta lo consulta a través del administrador.
- **Sueldo:** semanal, monto fijo **solo para Operadora 1 y Operadora 2**, independiente de las piezas. Se registra como `pago_empleada` con concepto `SUELDO` y periodo. La planchadora no recibe sueldo.
- Un reproceso no genera comisión nueva salvo que el administrador lo autorice.
- El pago se hace por **lote**: empleada + periodo (día para comisión, semana para sueldo) + método. Un pago en efectivo afecta el turno; transferencia no.
- El operador puede calcular y solicitar el pago; el administrador lo autoriza.
- **Cada empleada que maneja caja tiene su propio usuario y contraseña** (rol Operador) y es responsable del dinero de su caja hasta el corte o cambio de turno. La empleada que solo plancha no requiere usuario: queda en el catálogo para asignarle piezas y pagarle comisión. No se permiten cuentas compartidas.
- Empleadas actuales: **Operadora 1 y Operadora 2** (con cuenta) y **la planchadora** (sin cuenta). El administrador puede **agregar usuarios, desactivarlos** (baja lógica, sin borrar su historial), resetear contraseñas y asignar rol; el operador no administra usuarios.
- Toda comisión y todo pago quedan auditados. No se editan ni se borran; los errores se corrigen con reverso.

### 5.7 Turnos de caja y arqueo

- Solo puede haber **un turno abierto por operador** y **un turno abierto a la vez en la PC**.
- Apertura: fondo inicial en efectivo.
- Movimientos: cobros en efectivo, pagos a proveedores en efectivo, pagos de comisiones y sueldos en efectivo, gastos operativos en efectivo, devoluciones en efectivo, retiros del administrador y depósitos manuales con motivo.
- Cierre:
  - `efectivoEsperado = fondoInicial + ingresosEfectivo − egresosEfectivo`.
  - El operador cuenta el efectivo físico y captura `efectivoContado`.
  - `diferencia = contado − esperado`; se registra siempre, con observación.
  - Si la diferencia supera el umbral (propuesta: $20 MXN), el administrador debe revisar y autorizar el cierre.
- No se puede iniciar una operación nueva en un turno cerrado.
- Un corte de energía deja el turno abierto; al reiniciar se recupera y se cierra con el conteo físico.
- Tarjeta y transferencia se reportan aparte; no forman parte del efectivo esperado.

### 5.8 Tickets e impresión

- Formato térmico **80 mm, 48 caracteres por línea** (Font A, 12×24, 72 mm
  imprimibles; ADR-050). El ancho y las columnas viven en configuración, no en
  el código: las 32 columnas eran el supuesto de 58 mm y ya no aplican. Font B
  (64 columnas) existe pero no se usa por defecto. El modelo de impresora sigue
  por confirmar; el diseño debe probarse con la impresora real.
- Encabezado fijo:
  - **Limpio & Liso Lavandería**
  - Calle Ejemplo #000
  - Tel. 000 000 0000
  - "Nosotros lo hacemos por ti"
- Al guardar una orden se generan **tres copias** (en Fase 1, solo si no hay
  costura pendiente de autorización):
  1. **CLIENTE:** encabezado, folio, fecha, cliente, servicios, precios, total e IVA incluido, y leyenda para recoger. En Fase 1 no muestra promoción, domicilio, anticipo ni saldo (valen 0); se añaden cuando existan pagos.
  2. **CONTROL INTERNO:** igual que la del cliente + operador, hora, estado, notas internas y **empleadas/piezas de planchado** para control de comisión; folio grande.
  3. **CANASTA:** folio grande, cliente, servicios sin precios, observaciones de lavado y fecha estimada; espacio para marcar la entrega.
- Cada copia se registra como trabajo de impresión independiente, con estado PENDIENTE / EN_PROCESO / IMPRESO / FALLIDO e intentos.
- La orden se guarda aunque falle la impresora. Se puede reintentar o reimprimir.
- La reimpresión se marca "REIMPRESIÓN N.º X" y se audita; **no genera nuevo cobro ni nueva orden**.
- No hay confirmación física fiable por USB: se considera impreso cuando el trabajo fue aceptado por la cola; el personal verifica el papel. La contingencia es reimprimir.
- El folio es único y aparece en las tres copias. El número de orden es la clave de búsqueda y entrega.
- **Recibo de pago a proveedor (efectivo):** mismo formato de 80 mm, con encabezado, fecha, beneficiario, concepto, monto en número y letra, y espacio para **nombre y firma del proveedor**. Se imprime al registrar el gasto y se conserva como comprobante.

### 5.9 Folios y numeración

- Formato: `LAV-AAAA-000001`, secuencia anual.
- Se genera dentro de la transacción de creación, sin huecos por concurrencia.
- No se reutilizan folios cancelados.
- El ticket usa el folio de la orden + identificador de copia; no se requiere una numeración fiscal.

### 5.10 Auditoría y correcciones

- Son auditables: creación y cambio de estado de orden, cálculo, promociones aplicadas, pagos, devoluciones, asignación y pago de comisiones, pagos a proveedores, apertura/cierre de caja, cambios de precio/promoción, impresiones/reimpresiones, inicios de sesión y accesos remotos.
- Cada evento guarda: actor, fecha/hora, entidad, acción, datos antes/después y referencia.
- Las tablas de auditoría y de movimientos financieros son **append-only**: sin UPDATE ni DELETE desde la aplicación; se refuerzan con permisos/triggers.
- Las correcciones se hacen con un movimiento de reverso que referencia al original; nunca editando el original.
- Los eventos financieros llevan hash encadenado para detectar alteraciones.

### 5.11 Gastos operativos y egresos de caja

Todo movimiento de dinero se clasifica por **tipo de movimiento** y **método de pago** (efectivo, tarjeta de crédito, tarjeta de débito o transferencia). No todo lo que se paga con tarjeta sale de la caja:

| Movimiento | ¿Es gasto del negocio? | ¿Afecta caja? | ¿Afecta tarjeta? |
|---|---|---|---|
| Pago a proveedor en efectivo | Sí | Sí | No |
| Pago a proveedor con tarjeta de crédito | Sí | No | Aumenta saldo |
| Pago a proveedor con débito o transferencia | Sí | No | No (sale del banco) |
| Gasto operativo en efectivo | Sí | Sí | No |
| Gasto operativo con tarjeta de crédito | Sí | No | Aumenta saldo |
| Gasto operativo con débito o transferencia | Sí | No | No (sale del banco) |
| Pago a empleada | El **sueldo** es gasto al pagarse; la **comisión** ya se reconoció al causarse (el pago solo mueve caja); el anticipo queda por aplicar | Sí, si es efectivo | No |
| Retiro del administrador | **No** | Sí | No |
| Devolución a cliente | No (reverso de ingreso) | Sí, si es efectivo | No |
| **Pago a tarjeta de crédito** | **No** | Sí, si es efectivo | Reduce saldo |
| Ajuste de caja | No | Sí | No |

**Catálogo de gastos:**

- **Servicios:** luz, agua, gas, renta, internet/teléfono.
- **Limpieza:** jabón líquido, suavizante, jabón en polvo, jabón en barra, cloro, pinol, otros.
- **Insumos:** agua embotellada, bolsas, ganchos, papel, otros.
- **Mantenimiento:** refacciones, reparaciones.
- **Otros.**

Reglas:

- **Captura del gasto:** fecha, categoría, producto (si aplica), cantidad y unidad (ml, g, pieza), monto, método de pago, proveedor o beneficiario, concepto, periodo facturado (para luz, agua, gas y renta), referencia/comprobante y turno si es efectivo.
- **Servicios (luz, agua, gas):** se guarda el periodo facturado y, si se tiene, el consumo (kWh, m³); el monto es lo pagado. **Luz y agua tienen medidor independiente**; el **gas no tiene medidor**, así que se registra cada **llenado de tanque** con cantidad (kg o litros) y monto del ticket. La factura bimestral de agua se normaliza a mes. **El llenado es el gasto**: no se registra además como pago a proveedor.
- **Compras de limpieza:** se registra cantidad, unidad y costo total; el sistema calcula el **costo unitario**, el **promedio por producto** y alimenta el costeo por carga. **Solo se registran compras: no hay inventario ni existencias en la v1.**
- **Costos fijos recurrentes:** renta (**$4,000/mes**), internet (**$350/mes**), sueldos semanales y los demás que el dueño vaya indicando (varían mes a mes). Se guardan en un catálogo con monto y periodicidad; el sistema los normaliza a mes para el punto de equilibrio. **No se prorratean por carga.**
- **Pagos a empleadas:** conceptos `COMISION` (diaria, por pieza), `SUELDO` (semanal), `ANTICIPO` y `OTRO`. La comisión se liga a las comisiones causadas; el sueldo se registra con periodo semanal. **El pago de planchado es diario aunque la nota del cliente no esté pagada.**
- **Retiro del administrador:** monto, motivo y turno. **No es gasto**: se muestra en el flujo de efectivo y en el reporte de retiros del dueño, separado de la utilidad.
- **Método de pago:** `EFECTIVO`, `TARJETA_CREDITO`, `TARJETA_DEBITO` o `TRANSFERENCIA`. Si es tarjeta, se elige del catálogo de tarjetas (banco, tipo, últimos 4 dígitos).
- **Gasto en efectivo** afecta el turno y el arqueo; tarjeta, débito o transferencia se registran para el estado de resultados pero **no modifican el efectivo esperado**.
- **Tarjeta de crédito:** el gasto se reconoce **al comprar** y aumenta el saldo de la tarjeta; la compra **no** sale de la caja. El **pago a la tarjeta** es una salida posterior que **no es un gasto nuevo**.
- **Tarjeta de débito:** el gasto se reconoce al comprar y descuenta del banco; **no** afecta la caja y no genera saldo de tarjeta.
- **Pago a tarjeta de crédito:** se registra con fecha, tarjeta, monto, método (efectivo, transferencia o débito) y referencia. Si es en efectivo, genera un movimiento de caja tipo `PAGO_TARJETA` y entra al arqueo; **no es gasto**.
- **No se borra ni se edita**: los errores se corrigen con un reverso auditado.
- **Sin doble conteo:** un pago a proveedor se registra una sola vez (en `pago_proveedor`, no como gasto operativo); la comisión se reconoce como gasto al causarse y su pago es solo el movimiento de caja; la compra con tarjeta es el gasto y el pago a la tarjeta solo liquida la deuda.
- **Comprobantes:** gasto en efectivo con recibo interno firmado por el proveedor/beneficiario y ticket del proveedor cuando exista; gasto con tarjeta con el ticket y el estado de cuenta o referencia; transferencia con referencia.

#### 5.11.1 Tarjetas, utilidad neta y flujo de efectivo

**Catálogo de tarjetas:** nombre, tipo (`CREDITO` o `DEBITO`), banco, últimos 4 dígitos, día de corte y día de pago (solo crédito), activa.

**Reglas contables:**

- **Gasto devengado:** todo gasto se reconoce en la fecha en que se compra, sin importar si se pagó con efectivo, tarjeta o transferencia.
- **Utilidad neta del mes** = ingresos − gastos operativos (todos los métodos) − pagos a proveedores − comisiones causadas − sueldos pagados. **No se restan los pagos a tarjeta**: ya se restó la compra.
- **Flujo de efectivo** = entradas de efectivo − salidas de efectivo. Incluye los pagos a tarjeta hechos en efectivo; **no** incluye compras con tarjeta.
- **Saldo de tarjeta de crédito** = cargos con tarjeta − pagos a la tarjeta. Es una **deuda**, no un gasto del mes. Se muestra por tarjeta y en el total.
- **Tarjeta de débito:** no tiene saldo; el gasto ya salió del banco. Si el negocio quiere controlar el banco, se puede agregar después; la v1 no lleva saldo bancario.
- **Pago a tarjeta:** reduce el saldo y el efectivo/banco, pero no la utilidad. Si se paga en efectivo, aparece en el reporte de caja y en el arqueo.
- **Conciliación mensual:** cargos con tarjeta del mes vs pagos a tarjeta del mes vs saldo inicial/final. Una diferencia se investiga; no se ajusta a ciegas.
- **Tarjetas personales:** solo se registran compras del negocio. Si se usa una tarjeta personal, se marca el gasto como del negocio y el reembolso se registra aparte (fase posterior si se necesita).

**Ejemplo:**

```
Compra de jabón con tarjeta de crédito: $1,200  → gasto del mes, saldo tarjeta +1,200
Pago a la tarjeta en efectivo:          $1,200  → NO es gasto; caja −1,200; saldo tarjeta 0
Utilidad del mes: se resta $1,200 una sola vez (la compra)
Flujo de efectivo: se resta $1,200 (el pago)
```

**Reportes derivados:** gastos por método de pago, gastos por categoría, pagos a tarjetas, saldo por tarjeta, utilidad neta vs flujo de efectivo.

### 5.12 Costeo por carga, márgenes y punto de equilibrio

Objetivo: saber **cuánto cuesta una carga** —no solo un kilo— y si el precio deja margen.

**Por qué por carga:** las lavadoras consumen prácticamente la misma agua y electricidad con 1 kg que con 5 kg. Por eso el negocio fija un **mínimo de 5 kg por carga**: no es un costo, es una regla de rentabilidad. Una carga real puede ir de **1 a 10 kg** según cómo se separe la ropa (blancos, color, mezclilla), y el consumo de jabón sí varía un poco con el tamaño de la carga.

**Registro de cargas:** se captura **por orden**: cada línea de lavado o secado guarda el **número de cargas de máquina** que consumió (por defecto 1, editable). Si la ropa se separó por color o tipo, el operador sube el número de cargas. Así el sistema conoce las cargas reales del mes y puede costear por carga. Si alguna orden no se captura, se estima con la **carga promedio** (valor inicial 8 kg) y se marca como estimado.

**Costos del periodo (mensual):**

| Componente | Fuente | Comportamiento |
|---|---|---|
| Agua | Medidor independiente; factura del periodo | Fijo por carga |
| Luz | Medidor independiente; factura del periodo | Fijo por carga (se reparte lavado/secado) |
| Gas | **Llenado de tanque**: cantidad y monto del ticket | Por carga de secado (solo secadoras) |
| Limpieza | Compras: jabón líquido, suavizante, polvo, barra, cloro, pinol | Variable por kg |
| Renta, internet y sueldos | Costos fijos | No entran al costo por carga; van al punto de equilibrio |

**Normalización a mes:** la factura de agua suele ser bimestral; se divide entre los meses que cubre. El gas se registra por llenado; si un llenado cubre más de un mes, se prorratea o se suaviza con un **promedio móvil de 3 meses**. Luz y agua ya tienen medidor independiente, así que no se mezclan con la casa.

**Fórmulas:**

```
n_cargas_lavado = Σ cargas de lavado del mes
kg_real         = Σ peso real de lavado + express
kg_facturable   = Σ max(peso real, 5 kg) de lavado + express

costo_fijo_carga = (agua + luz_lavado) / n_cargas_lavado
costo_var_kg     = limpieza / kg_real

costo_carga_lavado(kg) = costo_fijo_carga + costo_var_kg × kg
costo_kg_lavado(kg)    = costo_carga_lavado(kg) / kg

n_cargas_secado    = Σ cargas de secado del mes
costo_carga_secado = (gas + luz_secado) / n_cargas_secado
```

- `luz_lavado` y `luz_secado` se reparten con un parámetro **`% luz lavado`** (configurable; propuesta inicial 70/30).
- El gas se asigna **100% al secado**, porque solo alimenta las secadoras.
- Si no se capturan cargas, se estima `n_cargas = kg / carga_promedio` y el resultado se marca como **estimado**.
- El jabón se consume según el **peso real**; el cliente paga sobre el **peso facturable**. Cuando la carga trae menos de 5 kg, el mínimo no usado es margen adicional.

**Márgenes por carga:**

```
ingreso_carga(kg) = max(5, kg) × precio_kg
margen_carga(kg)  = ingreso_carga(kg) − costo_carga_lavado(kg)
margen_%          = margen_carga / ingreso_carga
```

Se muestran tres escenarios —**5 kg (mínimo), 8 kg y 10 kg**— porque el mismo costo fijo se reparte mejor en cargas grandes. Con el precio actual de **$20/kg** y el mínimo de 5 kg, el ingreso mínimo por carga es **$100.00**.

El secado se compara igual: `ingreso_secado = max(75, kg × 15)`; `margen_secado = ingreso_secado − costo_carga_secado`.

> Ejemplo ilustrativo con cifras **supuestas** (no son los costos reales): 300 cargas de lavado y 900 kg en el mes; agua $1,200, luz de lavado $1,500, limpieza $2,400.
> - `costo_fijo_carga = (1,200 + 1,500) / 300 = $9.00`
> - `costo_var_kg = 2,400 / 900 = $2.6667`
> - Carga de 5 kg: `9 + 2.6667 × 5 = $22.33` → ingreso $100 → margen **$77.67**
> - Carga de 10 kg: `9 + 2.6667 × 10 = $35.67` → ingreso $200 → margen **$164.33**
>
> La carga de 5 kg deja menos margen por kilo, pero sigue siendo rentable; por eso el mínimo existe.

**Punto de equilibrio (en cargas):**

```
costos_fijos_mes = renta + internet + sueldos + otros gastos fijos
margen_carga_prom = ingreso_prom_carga − costo_carga_prom
punto_equilibrio_cargas = costos_fijos_mes / margen_carga_prom
punto_equilibrio_kg     = punto_equilibrio_cargas × carga_promedio
```

**Simulador:** “si cobro X por kg y la carga promedio es Y kg, gano Z al mes”.

**Sobre la optimización por derivada:**

Para maximizar ganancia con derivada se necesita una **función de demanda** `Q(p)`: cuántos kilos se venden a cada precio. La condición de óptimo es `(p − c) / p = −1 / elasticidad`. Sin datos de elasticidad, la derivada no se puede calcular; solo se puede mostrar el margen y el punto de equilibrio.

Plan por fases:

1. **MVP:** costo por carga y por kilo, margen de contribución, punto de equilibrio y simulador “si cobro X, gano Y”.
2. **Fase posterior:** estimar elasticidad con historial de precios, promociones y volumen; entonces sí calcular el precio óptimo y validarlo con experimentos controlados.

**Advertencias:** luz y agua ya tienen medidor independiente; el gas se controla por llenado y ticket. El costo por carga depende de que se registren las cargas reales: si no se capturan, el cálculo es una estimación. Las compras en volumen y las temporadas altas distorsionan el mes; por eso el promedio móvil de 3 meses.

### 5.13 Reportes de operación y dinero

**Diario:**

- **Caja actual:** fondo inicial + entradas en efectivo − salidas en efectivo, por turno.
- **Servicios recibidos hoy:** número de órdenes, kilos y **cargas** por tipo (lavado, planchado, secado, tintorería, costura, etc.).
- **Ropa pendiente de planchar:** piezas y órdenes con planchado no terminado.
- **Movimientos del día por método:** clientes (efectivo, tarjeta, transferencia), proveedores, gastos operativos, comisiones, sueldos, retiros del administrador y **pagos a tarjeta**.
- **Gastos con tarjeta del día:** compras con crédito y débito, separadas del efectivo.
- **Ventas del día** y ticket promedio.
- **Costo del día:** costo por carga con los datos del periodo y margen estimado.

**Semanal:**

- Ventas por día y por servicio.
- Gastos por categoría y compras de limpieza.
- **Compras con tarjeta vs pagos a tarjeta** y saldo por tarjeta.
- Efectivo neto, comisiones, sueldos y retiros del dueño.
- Comparación contra la semana anterior.

**Mensual:**

- Servicios, kilos y **cargas** del mes (lavado y secado).
- Ingresos brutos (pagos de clientes del periodo).
- Gastos por categoría y detalle de “en qué se gastó”.
- **Gastos por método de pago:** efectivo, tarjeta de crédito, tarjeta de débito y transferencia.
- **Pagos a tarjeta** (no son gasto) y **saldo por tarjeta** al cierre.
- Comisiones y sueldos, separados.
- Costos fijos del mes (renta $4,000, internet $350, sueldos, otros) y gastos variables.
- **Utilidad neta** = ingresos − gastos (todos los métodos) − comisiones − sueldos.
- **Flujo de efectivo** separado de la utilidad.
- **Conciliación de tarjetas:** cargos del mes vs pagos del mes vs saldo inicial/final.
- Retiros del administrador (separados, no son gasto).
- Costo por carga y por kilo, margen, punto de equilibrio en cargas y simulador de precio.
- Comparación mes contra mes.

**Definiciones contables del MVP:**

- **Ingreso bruto:** pagos de clientes registrados en el periodo. Tarjeta y transferencia cuentan como ingreso, pero no como efectivo en caja.
- **Gasto:** gasto operativo, pago a proveedor, **comisión causada** (no su pago) y **sueldo pagado**, sin importar el método. Una compra con tarjeta de crédito es gasto **al comprarse**.
- **Pago a tarjeta:** **no es gasto**; reduce el saldo de la tarjeta y, si es en efectivo, la caja.
- **Utilidad neta:** ingresos − gastos (todos los métodos) − comisiones − sueldos. **No** se restan los pagos a tarjeta.
- **Flujo de efectivo:** solo movimientos en efectivo; incluye pagos a tarjeta en efectivo, no compras con tarjeta.
- **Caja:** solo movimientos en efectivo.
- **Saldo de tarjeta:** cargos con tarjeta de crédito − pagos a la tarjeta; es deuda, no gasto.
- **Retiro del administrador:** no es gasto.
- Los reportes se generan **offline** desde la base local; exportación CSV y, opcionalmente, PDF.

### 5.14 Respaldos y recaptura

- Respaldo **diario automático** (al cierre, propuesta 21:00) y respaldo manual desde la app.
- Si la PC estaba apagada, la tarea se ejecuta al siguiente arranque.
- Copia consistente de SQLite (`VACUUM INTO` o API de backup), comprimida y cifrada.
- **Destino local:** carpeta `backups\` + copia a disco externo o USB rotativo. Sin nube en la v1.
- Retención propuesta: 30 diarios + 12 mensuales.
- Verificación: hash/tamaño y `PRAGMA integrity_check`; el estado del último respaldo se muestra en la app.
- Prueba de restauración mensual en carpeta aislada.
- **Apagado:** al cerrar la app se hace checkpoint de WAL y, si toca, respaldo; un apagón no debe dejar la base corrupta (`synchronous=FULL`).
- **Recaptura:** como el dueño aceptó perder hasta un día, los tickets impresos permiten reconstruir órdenes y pagos. El procedimiento se documenta y se prueba; los datos recapturados llevan marca `RECAPTURADO` y conservan la fecha original.

---

## 6. Modelo de dominio y datos

### 6.1 Módulos (monolito modular)

| Módulo | Responsabilidad |
|---|---|
| `identity` | Usuarios, roles, sesiones, permisos |
| `customer` | Clientes, teléfonos, direcciones, notas |
| `catalog` | Servicios, variantes, precios, tipos de cálculo, promociones y parámetros de domicilio |
| `order` | Órdenes, ítems, estados, cálculo y snapshots |
| `payment` | Pagos de clientes, anticipos, saldos, devoluciones |
| `cash` | Turnos, movimientos de caja, arqueo |
| `supplier` | Proveedores y pagos a proveedores |
| `expense` | Gastos operativos, compras de insumos y retiros del administrador |
| `card` | Tarjetas de crédito/débito, cargos y pagos a tarjeta |
| `commission` | Reglas, comisiones causadas, pagos a empleadas |
| `costing` | Costo por kilo/carga, márgenes y punto de equilibrio |
| `ticket` | Folios, trabajos de impresión, reimpresiones, PDF simulado |
| `report` | Reportes diarios, semanales, mensuales y exportaciones |
| `audit` | Eventos, hash encadenado, consulta |
| `backup` | Respaldos, verificación y estado |
| `shared` | Dinero, tiempo, identificadores, errores |

### 6.2 Agregados principales

- **Orden** (raíz): ítems, historial de estados, pagos asociados por referencia.
- **Cliente** (raíz): contactos y notas.
- **Catálogo** (raíz): servicios → variantes → precio vigente.
- **Turno de caja** (raíz): movimientos y arqueo.
- **Proveedor** (raíz): pagos.
- **Empleado** (raíz): reglas de comisión y comisiones.
- **Gasto operativo** (raíz): categoría, producto/insumo, monto, método y periodo.
- **Tarjeta** (raíz): tipo, banco, cargos y pagos; saldo calculado.
- **Retiro del administrador** (raíz): monto, motivo y turno.
- **Secuencia de folio** (raíz): contador anual.

### 6.3 Tablas tentativas

| Tabla | Campos clave |
|---|---|
| `usuario` | id, username, password_hash, nombre, rol, activo |
| `empleado` | id, nombre, usuario_id (opcional; obligatorio si maneja caja), es_comisionista, recibe_sueldo, activo |
| `cliente` | id, nombre, telefono, direccion, notas, frecuente, activo |
| `servicio` | id, codigo, nombre, tipo_calculo, requiere_autorizacion, activo, orden |
| `servicio_variante` | id, servicio_id, nombre, precio_centavos, precio_comision_centavos, es_grande, es_extra_grande, activo |
| `promocion` | id, nombre, dia_semana, servicio_id, precio_promocional_kg, requiere_pago_anticipado, vigente_desde, vigente_hasta, activo |
| `parametro_domicilio` | id, clave, valor, vigente_desde, activo (factor_viaje, rendimiento_km_l, precio_litro, margen_mantenimiento, minimo_centavos) |
| `orden` | id, folio, cliente_id, estado, fechas, subtotal, promocion_id, ahorro_promocion, domicilio_km, domicilio_detalle, domicilio_centavos, iva, total, anticipo, saldo, turno_id, creado_por, version |
| `orden_item` | id, orden_id, servicio_id, variante_id, descripcion, cantidad, peso_gramos, **cargas**, precio_unitario, multiplicador, subtotal, iva, promocion_aplicada, ahorro, autorizado_por, observaciones |
| `pago_cliente` | id, orden_id, metodo, monto, referencia, turno_id, recibido_por, fecha, estado, reverso_de |
| `turno_caja` | id, abierto_por, abierto_at, fondo_inicial, cerrado_por, cerrado_at, esperado, contado, diferencia, estado |
| `movimiento_caja` | id, turno_id, tipo (COBRO, PAGO_PROVEEDOR, PAGO_EMPLEADA, GASTO_OPERATIVO, RETIRO_ADMIN, DEVOLUCION, PAGO_TARJETA, AJUSTE), categoria, metodo, monto, referencia, descripcion, creado_por, fecha, reverso_de |
| `proveedor` | id, nombre, contacto, categoria, activo |
| `pago_proveedor` | id, proveedor_id, beneficiario, categoria, fecha, monto, metodo, tarjeta_id, concepto, referencia, turno_id, creado_por, recibo_impreso, firma_proveedor, estado, reverso_de |
| `categoria_gasto` | id, nombre, tipo (SERVICIO, LIMPIEZA, INSUMO, MANTENIMIENTO, OTRO), activo |
| `producto_limpieza` | id, nombre, unidad (ML, G, PIEZA), activo |
| `gasto_operativo` | id, categoria_id, producto_id, fecha, periodo_desde, periodo_hasta, cantidad, unidad, monto, metodo, tarjeta_id, proveedor_id, concepto, referencia, turno_id, creado_por, estado, reverso_de |
| `tarjeta` | id, nombre, tipo (CREDITO, DEBITO), banco, ultimos4, dia_corte, dia_pago, activa |
| `pago_tarjeta` | id, tarjeta_id, fecha, monto, metodo (EFECTIVO, TRANSFERENCIA, TARJETA_DEBITO), referencia, turno_id, creado_por, estado, reverso_de |
| `llenado_gas` | id, fecha, cantidad_kg, monto, proveedor_id, ticket_ref, periodo_desde, periodo_hasta, turno_id, creado_por, estado |
| `gasto_fijo_recurrente` | id, nombre, categoria_id, monto_centavos, periodicidad (MENSUAL, SEMANAL, BIMESTRAL, ANUAL), vigente_desde, activo |
| `retiro_admin` | id, fecha, monto, motivo, turno_id, creado_por, estado |
| `comision_regla` | id, servicio_id, tipo, valor_normal_centavos, valor_grande_centavos, valor_extra_grande_centavos, modo_extra_grande (FIJO), redondeo, activo |
| `comision` | id, planchado_trabajo_id, empleado_id, cantidad_piezas, es_pieza_grande, es_pieza_extra_grande, monto_calculado, monto_redondeado, estado, calculado_at, pago_empleada_id |
| `pago_empleada` | id, empleado_id, concepto (COMISION, SUELDO, ANTICIPO, OTRO), periodo_desde, periodo_hasta, monto, metodo, turno_id, fecha, creado_por, estado, reverso_de |
| `planchado_trabajo` | id, orden_item_id, empleado_id, piezas, estado (PENDIENTE, EN_PROCESO, TERMINADO), iniciado_at, terminado_at |
| `resumen_diario` | fecha, ordenes, kg_lavado_real, kg_facturable, kg_secado, cargas_lavado, cargas_secado, ingresos, gastos_efectivo, gastos_tarjeta, gastos_transferencia, pagos_tarjeta, comisiones, sueldos, retiros, costo_carga, utilidad_neta, efectivo_neto |
| `ticket_impresion` | id, orden_id, copia, estado, intentos, impreso_at, usuario_id, reimpresion_de |
| `evento_auditoria` | id, entidad, entidad_id, accion, actor_id, timestamp, antes, despues, hash_anterior, hash_actual |
| `secuencia_folio` | anio, ultimo_numero |
| `flyway_schema_history` | version, description, checksum, installed_on (gestionada por Flyway; reemplaza a `schema_version`) |

### 6.4 Invariantes

- Todos los montos son enteros en centavos; todos los pesos, enteros en gramos.
- `monto > 0` en pagos; `cantidad > 0`; `peso_gramos >= 0`, y **`peso_gramos > 0` obligatorio en todo servicio `POR_KG`** (incluido secado). Las líneas por pieza llevan `peso_gramos = 0`.
- `saldo = total − suma(pagos activos) + suma(devoluciones)`.
- `total = subtotal − ahorroPromocion + domicilio`.
- El ahorro de promoción solo existe si la orden se pagó completa al crearse y cumple la regla de miércoles.
- La suma de piezas comisionadas de una línea de planchado es igual a la cantidad de piezas de esa línea.
- La comisión se redondea hacia arriba a pesos enteros; el monto redondeado es el que se paga y se audita.
- El domicilio guarda km y parámetros usados; cambiar la gasolina no altera órdenes históricas.
- Cada empleada que maneja caja tiene un usuario propio; la planchadora sin caja no requiere usuario y se registra solo en el catálogo.
- Un turno abierto por operador; un turno abierto por PC.
- Un folio único por año; sin reutilización.
- Una comisión no puede pagarse dos veces; un pago no puede revertirse dos veces.
- **El retiro del administrador no es gasto**: reduce caja pero no utilidad.
- **Un gasto pagado en efectivo** genera un movimiento de caja; pagado por transferencia o tarjeta no altera el efectivo esperado.
- **Compra con tarjeta de crédito:** es gasto al comprarse y aumenta el saldo de la tarjeta; el pago posterior **no es gasto** y solo reduce el saldo.
- **Pago a tarjeta:** si es en efectivo, genera movimiento de caja tipo `PAGO_TARJETA`; nunca se suma como gasto.
- **Saldo de tarjeta** = cargos con tarjeta − pagos a la tarjeta; es deuda, no gasto.
- **Sin doble conteo:** pago a proveedor y gasto operativo son excluyentes; la comisión se reconoce como gasto al causarse y su pago no se suma otra vez; la compra con tarjeta y el pago a la tarjeta no se suman dos veces.
- **La pieza extra-grande** se comisiona a **$30 fijos**, no como múltiplo de la normal.
- **El sueldo semanal** solo aplica a Operadora 1 y Operadora 2; la planchadora solo recibe comisión por pieza.
- **Costo por carga** = costo fijo por carga (agua + luz de lavado) + costo variable por kg (limpieza) × kg; el costo por kilo depende del tamaño de la carga. Se recalcula con los datos del periodo.
- **Renta y sueldos no entran al costo por carga**: son costos fijos y se usan en el punto de equilibrio.
- **La comisión se paga diario** aunque la nota del cliente no esté pagada; el sueldo se paga semanal. Ambos quedan auditados.
- **Ropa pendiente de planchar** = suma de piezas de `planchado_trabajo` en estado PENDIENTE o EN_PROCESO.
- **Ingreso bruto** = pagos de clientes del periodo; **utilidad neta** = ingresos − gastos (todos los métodos) − comisiones − sueldos, sin retiros del dueño y sin restar los pagos a tarjeta.
- Las tablas financieras y de auditoría no admiten DELETE.

---

## 7. Arquitectura y decisiones técnicas

### 7.1 Stack propuesto

| Capa | Decisión | Motivo |
|---|---|---|
| Lenguaje | **Java 25 LTS (Temurin)** | LTS, compatible con Spring Boot 4.2 (Java 17–27); alineado con IDEA y AGENTS |
| Build | Gradle 9.9.x (wrapper incluido) | Ya existe; Kotlin DSL |
| Framework | **Spring Boot 4.2.x estable** | Madurez, seguridad, ecosistema; sin versiones milestone |
| UI | **Thymeleaf + HTMX + CSS propio**, servidor local | Sin SPA ni Node; bajo consumo; todo servido localmente |
| Seguridad | Spring Security | Roles, sesiones, CSRF, hash de contraseñas |
| Persistencia | **SQLite 3.54.x en WAL + JdbcClient/SQL** | Sin servidor, ACID, archivo único, bajo consumo |
| Migraciones | **Flyway 12.11.0** (BOM de Boot 4.2), forward-only en `db/migration/Vn__*.sql` | Verificado con SQLite 3.54; checksums y validación sin código propio |
| Impresión | `escpos-coffee` 4.1.0 tras puerto `TicketPrinter` + **PDFBox 3.x** para PDF de pruebas | MIT/Apache 2.0; adaptador real, PDF y simulado |
| Empaquetado | `jpackage` + `jlink` (app-image + WinSW; sin MSI/WiX) | Runtime incluido; instalación Windows sin internet |
| Respaldos | `VACUUM INTO` + carpeta local + disco externo/USB | Sin dependencia de nube en v1 |
| Remoto | **No en v1**; fase posterior (Tailscale o Cloudflare Tunnel) | La PC no está 24/7 y puede no tener internet |
| Offline | Assets, fuentes y librerías empaquetados; sin CDN ni telemetría | La v1 debe operar sin internet |
| Pruebas | JUnit 5, AssertJ, Mockito, Spring Boot Test, ArchUnit | Unitarias, integración, arquitectura |
| Observabilidad | Logs rotados + Actuator local + pantalla de diagnóstico | Sin servicios externos |

### 7.2 Decisiones (ADR resumidas)

| ADR | Decisión | Estado | Razón |
|---|---|---|---|
| ADR-001 | Monolito modular; **no microservicios, no Kafka** | Aprobada en el plan | Una PC, un usuario; evitar complejidad |
| ADR-002 | SQLite WAL, un solo escritor | Implementada en Fase 0 | Cero servidor; suficiente para una caja |
| ADR-003 | Java 25 LTS + Boot 4.2 estable; eliminar Java 27, Modulith M1 y docker-compose | Implementada en Fase 0 | Coherencia de toolchain y estabilidad |
| ADR-004 | UI web local server-rendered; sin SPA | Propuesta | Bajo consumo y todo local |
| ADR-005 | Dinero en centavos enteros; pesos en gramos | Propuesta | Exactitud financiera |
| ADR-006 | Impresión por cola en BD, 3 trabajos idempotentes | Propuesta | Tolerancia a fallos y auditoría |
| ADR-007 | Comisiones = empleadas por pieza de planchado; pieza grande ×2 | Confirmada por el dueño | Corrige el supuesto inicial |
| ADR-008 | Respaldo diario + recaptura por tickets | Confirmada por el dueño | RPO aceptado |
| ADR-009 | Consulta remota de solo lectura, sin exponer la BD | **Fase posterior** | La v1 es offline y la PC no está 24/7 |
| ADR-010 | Auditoría append-only con reversos | Propuesta | Integridad del dinero |
| ADR-011 | Sin JPA/Hibernate; SQL explícito con JdbcClient | Propuesta | SQLite y consultas predecibles |
| ADR-012 | Sin Docker en producción local | Implementada en Fase 0 | RAM/CPU y simplicidad operativa |
| ADR-013 | Promoción de miércoles automática, sin descuentos manuales | Confirmada por el dueño | Precio especial solo con pago total anticipado |
| ADR-014 | Domicilio calculado por kilómetros con fórmula configurable; sin zonas; mínimo $30 | Confirmada por el dueño | El dueño calcula distancia en Google Maps y aplica factor 4, 8 km/l, $24/l y **35%** de mantenimiento (corregido el 2026-12-08; antes decía 30%) |
| ADR-015 | Proveedores independientes de órdenes y tickets | Confirmada por el dueño | Son gastos operativos, no servicios de una nota |
| ADR-016 | Comisión de planchado **$5 normal / $10 grande / $30 extra-grande**; redondeo hacia arriba a peso | Confirmada por el dueño | La extra-grande es precio fijo, no múltiplo |
| ADR-017 | Recibo impreso firmado por el proveedor en pagos en efectivo | Confirmada por el dueño | Respaldo del gasto y del arqueo |
| ADR-018 | Cancelaciones y devoluciones requieren aprobación del administrador | Confirmada por el dueño | Cuadrar la operación; ropa no reclamada se guarda 1 mes y luego se dona |
| ADR-019 | Costura con precio variable autorizado; tintorería **pospuesta** | Confirmada por el dueño; tintorería no disponible aún | La v1 no ofrece tintorería |
| ADR-020 | Sin límite de efectivo para proveedores; recibo firmado + ticket del proveedor | Confirmada por el dueño | El control es documental, no un umbral |
| ADR-021 | v1 100% local y sin internet; remoto y nube en fase posterior | Confirmada por el dueño | La PC puede no tener internet y no está 24/7 |
| ADR-022 | Impresora PDF simulada para pruebas y contingencia | Confirmada por el dueño | Permite desarrollar y probar sin impresora física |
| ADR-023 | Gastos operativos, pagos a empleadas y retiros del administrador en el mismo libro de caja | Confirmada por el dueño | Todo egreso de efectivo debe cuadrar |
| ADR-024 | Retiro del administrador no es gasto; se reporta aparte | Confirmada por el dueño | Evitar distorsionar la utilidad |
| ADR-025 | Costo por lavado con agua, gas, luz y limpieza; optimización por derivada en fase posterior | Confirmada por el dueño | Sin elasticidad no se puede optimizar el precio |
| ADR-026 | Costeo **por carga**: componente fijo por carga (agua + luz) + variable por kg (limpieza); el mínimo de 5 kg es regla de rentabilidad | Confirmada por el dueño | La lavadora consume casi lo mismo con 1 kg que con 5 kg |
| ADR-027 | **Sueldo semanal** + **comisión diaria** por pieza planchada, pagada aunque la nota no esté cobrada | Confirmada por el dueño | Separa sueldo fijo de pago variable y refleja el trabajo realizado |
| ADR-028 | Luz y agua con medidor independiente; gas sin medidor, registrado por **llenado** y ticket | Confirmada por el dueño | Permite un costo por carga trazable |
| ADR-029 | Gastos con **tarjeta de crédito/débito** y **pagos a tarjeta**: la compra es gasto al devengarse; el pago a la tarjeta no es gasto, solo liquida deuda | Confirmada por el dueño | Utilidad neta separada del flujo de efectivo y saldo de tarjeta |
| ADR-030 | **Pieza extra-grande** con precio fijo $60 / comisión $30 (sotanas, vestidos largos, manteles) | Confirmada por el dueño | No es múltiplo; simplifica el cálculo |
| ADR-031 | El servidor HTTP escucha **solo en `127.0.0.1`**; nunca en la LAN | Implementada en Fase 0 | Una caja, una PC: no exponer datos de clientes ni dinero |
| ADR-032 | Impresión por puerto `TicketPrinter`: ESC/POS (`escpos-coffee` sobre `javax.print`) + PDFBox 3.x + adaptador falso; **sin USB raw** | Propuesta; ver `docs/SPIKES-FASE-0.md` §2 | Un solo driver, sin libs nativas ni permisos extra |
| ADR-033 | Empaquetado offline con `jpackage --type app-image` + **WinSW**; sin MSI/WiX ni Docker | Propuesta; ver `docs/SPIKES-FASE-0.md` §3 | Instalación y rollback simples sin internet |
| ADR-034 | Migraciones con **Flyway 12.11.0** (BOM de Boot 4.2) sobre SQLite, forward-only en `db/migration/Vn__*.sql`; sin `flyway-database-nc-sqlite` ni runner propio | Implementada en Fase 0 | Checksums y validación probados; no reimplementar casos borde con dinero |
| ADR-035 | Primer administrador por `/setup` de un solo uso; sin credenciales por defecto | Aprobada; ver `docs/FASE-1-ESPECIFICACION.md` §6 | Evita contraseñas semilla y funciona offline |
| ADR-036 | Una migración por fase: `V1` esquema de Fase 1, `V2` datos iniciales; sin tablas futuras | Aprobada; ver especificación §4–5 | Evita congelar tablas que aún no se usan |
| ADR-037 | Fechas-hora en **epoch UTC**; fechas de negocio en `America/Mexico_City` | Aprobada; ver especificación §3 | Evita ambigüedad de zona y DST en reportes |
| ADR-038 | IVA incluido **informativo** (`iva_centavos = round(total×16/116)`); nunca se suma | Aprobada; ver especificación §7.3 | Coincide con la lista de precios y evita doble cobro |
| ADR-039 | Mínimos (`minimo_gramos`, `minimo_centavos`) como datos del catálogo, no constantes | Aprobada; ver especificación §4–5 | El administrador ajusta reglas sin recompilar |
| ADR-040 | Cola de tickets con estado `EN_PROCESO` + `claimado_at` y recuperación al arranque; nunca se marca `IMPRESO` antes de imprimir | Aprobada; ver especificación §11.4 | Evita perder copias si el proceso muere a mitad de la impresión |
| ADR-041 | `/autorizaciones/**`, cancelar y reproceso se autorizan explícitamente por rol en el filtro y se revalidan en el servicio | Aprobada; ver especificación §12 | Impide que el operador autorice su propia costura o cancele órdenes |
| ADR-042 | `LOGIN_FALLO` se audita **siempre** con `actor_id` nulo; la cuenta intentada va en `entidad_id` y en `despues` | Aprobada; ver especificación §13 | Un intento no autenticado no puede atribuirse a la cuenta: quien falla no es el actor, y así no se envenena la traza con el id de la víctima |
| ADR-043 | Cambiar el rol de un usuario **también** expira sus sesiones activas, igual que el reset de contraseña y la desactivación | Aprobada; ver especificación §12 | Las autoridades se cachean en la sesión: sin esto un administrador degradado conserva el rol hasta 30 minutos |
| ADR-044 | `LOGOUT` se audita sin snapshots (`antes` y `despues` nulos); `USUARIO_ROL_CAMBIADO` se agrega a los eventos mínimos de §13 | Aprobada; ver especificación §13 | El cierre de sesión no cambia estado de negocio, y el cambio de rol sí es un evento de seguridad que debe quedar registrado |
| ADR-045 | La identidad del negocio (nombre, dirección, teléfono, lema) es **dato capturado en `/setup`**, guardado en la tabla `negocio`; el repositorio no contiene datos reales | Aprobada; ver especificación §6 y §15 | El repositorio es público: los datos personales del negocio y de las empleadas se capturan en la instalación, no se publican |
| ADR-046 | El catálogo **solo ofrece lo que se puede cobrar**: un servicio sin precio no aparece en la captura, y tintorería se modela como servicios `POR_PIEZA` que el administrador agrega cuando defina precios | Aprobada; ver especificación §5.4 | El dueño pidió omitir los servicios sin precio y dejar la puerta abierta para agregarlos después desde el sistema, sin recompilar ni esperar una versión nueva |
| ADR-047 | El cliente lo pueden crear y editar Operador y Administrador, **también en línea desde la captura de la orden**, con persistencia inmediata y aviso si el teléfono ya existe | Aprobada; ver especificación §5.5 y §14 | En el mostrador, salir de la nota para dar de alta un cliente hace perder la captura; un cliente sin órdenes es inofensivo y un teléfono compartido no debe bloquear la venta |
| ADR-048 | Las columnas de búsqueda derivadas (`nombre_normalizado`) las calcula **siempre la aplicación**; una migración **Java** (`V6`) las recalcula una vez, porque `lower()` de SQLite no quita acentos. La búsqueda compara con `instr()` (literal), no con `LIKE`, para que `%` y `_` no actúen como comodines | Aprobada; ver especificación §5.5 | El backfill de `V5` con `lower()` dejaba "María" como "maría" y la búsqueda sin acentos no la encontraba; un `LIKE` sin escapar convertía un `%` tecleado en el mostrador en un listado arbitrario de clientes |
| ADR-049 | Planchado se cobra por **tramos de unidades** (1–12), no por pieza suelta: Normal = 1 unidad y Grande = 2; la tabla puede ser **no monótona** (10 = $120, 11 = $135, 12 = $120). El tramo se calcula por **orden** sobre las unidades del servicio. La pieza extra-grande pasa a un servicio aparte, **Planchado especial** ($60 al cliente / $30 interno), que **no** cuenta para el tramo. La comisión es lineal por unidad ($5) y no se prorratea con el descuento | Aprobada; ver especificación §5.6 y §7.1 | El dueño cobra por volumen —media docena y docena más baratas— pero paga el planchado lineal por pieza; separar el especial evita que una prenda difícil se mezcle con el descuento por cantidad |
| ADR-050 | El ticket térmico pasa a **80 mm y 48 columnas** (Font A, 12×24, 72 mm imprimibles); el ancho y las columnas viven en configuración y el renderizador trunca según ese valor. Se conservan CP858, el truncado con `...` y las tres copias; el esquema no cambia | Aprobada por el dueño el 2026-12-12; ver especificación §11.2 | La impresora que se evalúa (Epson TM-T20IVL) es de 80 mm; el ticket de 58 mm con 32 columnas quedaba apretado en el mostrador y el ancho mayor permite descripciones completas y el folio grande de la copia de canasta. El modelo y la interfaz siguen por confirmar |
| ADR-051 | `orden_item.autorizado_por` queda `NULL` **solo** en las líneas cuyo servicio requiere autorización (costura); las demás líneas se firman con el usuario que creó la orden | Aprobada por el Architect; ver especificación §4 | Corrige la nota anterior, que invertía el signo: el `NULL` delimita exactamente lo que bloquea `EN_PROCESO` (costura sin autorizar) y no depende de cambios futuros del catálogo, mientras que firmar con el creador evita bloqueos permanentes en servicios que nunca se autorizan |
| ADR-052 | **Editar líneas re-resuelve desde el catálogo actual**: la orden se recalcula con los servicios y variantes tal como están hoy, no con el snapshot con el que se creó. Una orden en `RECIBIDA` con una variante desactivada **no se puede editar** hasta que el administrador la reactive | Aprobada por el Architect (subcorte 3B) | Limitación aceptada de Fase 1: prefieren reactivar la variante antes que guardar un precio congelado fuera del catálogo; las órdenes ya guardadas no se tocan (su snapshot vive en `orden_item`) |
| ADR-053 | **Dependencias del módulo `ticket`**: depende de `shared` y `audit` (nunca de `order`, `catalog`, `customer`, `identity` ni `negocio`) y no lee la tabla `orden`: la cola pide el documento y el folio por la interfaz propia `TicketDocuments`, que implementa `order`. `audit` solo depende de `shared`, así que `ticket → audit → shared` no forma ciclo | Aprobada por el Architect (revisión del corte de tickets) | La cola escribe `TICKET_IMPRESO`/`TICKET_FALLIDO`/`TICKET_REIMPRESO` en la misma transacción que el cambio de estado del trabajo (§11.4), y eso exige `ticket → audit`; el límite real es no conocer `order`. Las reglas las verifica `ArquitecturaModulosTest` con ArchUnit |
| ADR-054 | **Ajustes de acceso tras la prueba del dueño**: (1) la contraseña se valida **por rol destino** —mínimo **8** para Administrador y **5** para Operador y Soporte, sin reglas de símbolos ni mayúsculas, siempre distinta del username y con confirmación coincidente—; (2) **sin credencial por defecto**: `/setup` sigue creando el primer administrador en el primer arranque, precarga el usuario `admin` y explica que no existe ninguna cuenta hasta completarlo; (3) **visibilidad cierta por rol**: `/` (Panel) exige `OPERADOR`/`ADMINISTRADOR` en el filtro, Soporte aterriza en `/soporte` tras el login y su menú no muestra Panel, Clientes, Órdenes ni Catálogo. La matriz pantalla×rol quedó documentada en la especificación §12 | Aprobada por el Architect; ver especificación §6 y §12 | El repo es público: una clave fija sería una puerta trasera. Un técnico de soporte no debe ver precios, clientes ni dinero, y que el Panel le diera 403 tras entrar parecía un error; con su propia pantalla y su propio destino de login, la restricción se entiende sin explicación |
| ADR-056 | **Modificar órdenes en proceso, secado por pesar en seco y domicilio solo-entrega**: (1) `/editar` opera en `RECIBIDA` **y** `EN_PROCESO` (folio, cliente y estado se conservan; `LISTA` solo vuelve vía reproceso del admin); Operador y Admin editan servicios y cantidades, pero **cambiar el monto de una línea de precio variable es solo del Administrador** (403 de dominio para el operador), y una costura cuyo monto cambie vuelve a `autorizado_por = NULL` (ADR-051); la línea se empareja con la previa por **servicio, variante y monto —prefiriendo la misma posición, nunca por descripción—** y una línea variable nueva en `EN_PROCESO` también exige Administrador; la cola de autorizaciones opera en `RECIBIDA` y `EN_PROCESO` (no en `LISTA`/`CANCELADA`); (2) el Secado admite la marca **«Aún no lo peso»**: la línea queda pendiente con peso 0 y subtotal 0 —fuera del total—, no bloquea `EN_PROCESO` ni los tickets pero **bloquea `LISTA`** hasta capturar los kilos; cualquier otro `POR_KG` con0 sigue rechazado; (3) el domicilio tiene dos modos: **Recoger y entregar** (factor 4) y **Solo entrega** (factor 2), elegidos en el panel y guardados con el resto del snapshot en `domicilio_detalle`; la nota y los tickets siguen mostrando solo «Servicio a domicilio» + costo | Decisiones del dueño para el prototipo; ver especificación §7.1.1, §9 y §14 | La nota física permite agregar servicios y corregir notas a mitad del proceso y el sistema debe reflejarlo con auditoría (`ORDEN_EDITADA`) y reimpresión; el secado espera la báscula sin inventar importes; el domicilio solo-entrega cuesta la mitad de ida y vuelta (5 km → $41.00 vs $81.00) |
| ADR-055 | **Captura v2 con botones por niveles y domicilio adelantado**: (1) la captura deja de ser una matriz precargada y pasa a **botones derivados del catálogo `vendible()`** (grupos Lavado/Planchado/Secado/Costura/Otros por código, sin recompilar para servicios nuevos), con la nota resultante como estado del formulario; (2) el **domicilio se adelanta a la captura**: panel mínimo de km de ida → «Costo a cobrar: $X», una sola vez por orden (`domicilio_metros` + snapshot interno `domicilio_detalle` con km, parámetros y desglose; sin desglose en pantalla, nota ni tickets), fórmula `max($30, ceil_a_peso(km_ida×4/8×$24×1.35))` con parámetros por defecto en `lava.domicilio`; (3) **tintorería** como servicio genérico `PRECIO_VARIABLE` **sin** bloqueo de autorización (`requiere_autorizacion=0`): captura concepto+costo y el admin corrige en edición RECIBIDA, mientras costura conserva su bloqueo; (4) **Tapete chico a $70.00** | Decisiones cerradas del dueño (captura v2); ver especificación §7.1.1 y §11.1 | Un servicio nuevo (p. ej. «Gorra») entra en «Otros servicios» sin tocar código ni recompilar; el domicilio con precio congelado por snapshot sobrevive a subidas de gasolina; sin autorización en tintorería el operador no se atasca y la corrección queda auditada en la edición; las copias de ticket muestran lo que cada interlocutor necesita (CLIENTE sin dirección ni teléfono, CONTROL con datos completos, CANASTA solo nombre y servicios) |
| ADR-057 | **Entrega hoy solo con lavado express**: (1) la fecha de entrega es **hoy** (zona del negocio, `Reloj` inyectado) solo si la nota final incluye el servicio semilla `EXPRESS` —la detección es por el **código del catálogo resuelto**, nunca por el texto de la pantalla—; crear o editar sin express rechaza con `ReglaNegocioException` **422** «La entrega hoy solo aplica si la orden incluye lavado express. Elija otro día de entrega.», **antes** de consumir el folio o tocar los ítems; (2) las casillas L M M J V S calculan la ocurrencia del día desde **hoy**, que el servidor renderiza en `data-hoy` (mismo reloj y zona que la regla) junto a `data-express`; si la ocurrencia cae en hoy y la nota no tiene express con kilos, la casilla salta **+7 días** a la próxima semana; con express, hoy sí; (3) sin JS sigue mandando el input de fecha y la validación del servidor | Regla pedida para el prototipo; ver especificación §14.2 | La nota física permite elegir el día con casillas y el mostrador quiere ofrecer «entrega hoy» solo cuando el trabajo express lo permite: la UI no puede quedar en desacuerdo con el servidor, por eso la fecha base la renderiza el servidor y la regla vive en crear y editar |
| ADR-058 | **Teléfono exacto, cliente opcional y domicilio autocontenido**: (1) el teléfono —de **cliente** y de **negocio** (`/setup` y `/negocio`)— si viene informado debe ser **exactamente10 dígitos** `[0-9]{10}`: se rechazan9 o11 y cualquier letra, símbolo, espacio, guion o paréntesis con el error junto al campo («Escriba un teléfono de10 dígitos, sin espacios ni símbolos.»), **validado tal cual viene y sin autocorrección**; la búsqueda de clientes/órdenes no cambia; (2) en el cliente solo el **nombre** es obligatorio: teléfono vacío = sin teléfono (sin chequeo de duplicado) y dirección vacía se guarda vacía; (3) si al agregar o actualizar el **domicilio** el cliente elegido no tiene dirección o teléfono de10, el panel muestra «Domicilio del cliente» y «Teléfono del cliente (10 dígitos)» con el botón **«Guardar datos del cliente»** que valida y persiste con `ClienteService.editar` —auditoría `CLIENTE_EDITADO`— **antes** de calcular el costo, sin perder los km ni el modo elegido; si el teléfono ya está registrado no se guarda en silencio: muestra las coincidencias y un botón **«Guardar de todos modos»** que reenvía la confirmación explícita (ADR-047); sin cliente, el panel avisa «Elija un cliente…»; (4) el alta rápida de `/ordenes/nueva` se despliega **inmediatamente debajo de su botón** dentro del bloque de cliente y, al crear o elegir cliente, el foco salta al **primer botón de servicio** | Decisiones cerradas tras la prueba del dueño; ver especificación §5.5 y §6 | El mostrador teclea el teléfono tal como lo tiene anotado y una llamada sale mal con9 dígitos; completar dirección y teléfono desde el propio panel evita que la entrega se atrase por un dato que se tiene a la mano; y el alta rápida al final de la página obligaba a hacer scroll para seguir capturando |
| ADR-059 | **Nunca JSON ni `status`999 en el navegador**: (1) el `CsrfFilter` maneja el token inválido con **su propio** `accessDeniedHandler` —por defecto `sendError(403)`, que en el prototipo terminaba en el `/error` de Boot como JSON con `status`999—; `SecurityConfig` lo sustituye por `ManejadorCsrfCaducado`, que **para peticiones con `Accept: text/html`** redirige a `/login?csrf` (POST al propio login) o `/login?expired` (cualquier otro POST), con el aviso «Su sesión caducó. Vuelva a iniciar sesión.» en `login.html`; sin ese Accept conserva un **403** claro. El token sigue rechazándose: nunca se autentica ni se ejecuta la acción; (2) `ErroresWeb` traduce `NoHandlerFoundException`/`NoResourceFoundException` a la vista `error` con «Página no encontrada» (404 en español, sin JSON) y (3) `PaginasDeError` + `ErrorAmigableController` registran páginas amigables para403/404/500 y excepciones —«No tiene permiso para ver esta pantalla», «Página no encontrada»— reutilizando la vista `error`; los endpoints de `/actuator` conservan su JSON | Causa raíz confirmada reproduciendo el escenario (token de una sesión con otra cookie; ver reporte); spec §16.3 | La sesión vive en memoria: cada reinicio del servidor invalida las cookies y el navegador se encontraba con una página JSON cruda en vez de un aviso que se entiende; el resto de errores de navegador (404,403,500) también pasan a páginas en español llano |
| ADR-060 | **Pago en la captura y promoción de miércoles (Fase 2, primer corte)**: (1) tabla `pago` inmutable (V10; sin UPDATE/DELETE desde la app) con monto, método `EFECTIVO/TARJETA/TRANSFERENCIA`, referencia opcional y, solo en efectivo, recibido/cambio calculados en el servidor; `anticipo_centavos` es la suma de pagos y `saldo_centavos = total − anticipo` (nunca negativo; pago mayor que el total —ya con promo si aplica— se rechaza antes de consumir folio); (2) la captura y la edición aceptan un pago «ahora» junto a la nota (vacío/0 = sin pago; cambio en vivo desde el servidor) y el detalle registra pagos posteriores sobre el saldo con las mismas validaciones y auditoría `PAGO_REGISTRADO`; en edición los pagos previos se conservan y si el nuevo total baja de lo pagado se rechaza; (3) la **promoción de miércoles** (semilla `LAVADO_SEED`/V2: `LAVADO` con `permite_promocion`, 1800¢/kg, día 3, pago anticipado) baja el precio del lavado normal a ese precio por kilo —ahorro por línea `(precioKg − precioPromoKg) × pesoFacturable / 1000` con `roundHalfUp`, guardado en `orden.promocion_id`/`ahorro_promocion_centavos` y por línea— **solo** si es miércoles (fecha del negocio), el método es efectivo o transferencia y el pago anticipado cubre el total ya con promo; tarjeta, pago parcial o pago posterior **no** la aplican, y express nunca entra; (4) los tickets CLIENTE/CONTROL muestran renglón «Promoción miércoles» negativo, «Anticipo», «Saldo» y marca «PAGADO» con saldo 0 (CANASTA sin precios) | Primer corte de Fase 2 aprobado para esta tanda; ver especificación §7.1 y §11.1 | El mostrador cobra una parte o todo al recibir la ropa; registrar ese pago en la propia orden cierra el saldo sin caja separada y la promo de miércoles —ya sembrada desde la Fase 1— premia justo el pago anticipado en efectivo/transferencia |
| ADR-061 | **Pago por recibido, entrega bloqueada por saldo y fecha por defecto**: (1) en captura/edición no hay campo «monto pagado»: el método (default Efectivo) y el monto recibido definen la intención —el servidor fija el aplicado (`min(recibido, resto)` en efectivo, con cambio = recibido − aplicado; total del resto en tarjeta/transferencia, sin cambio)—; la referencia de V10 queda sin uso en la UI y el contrato; el pago posterior en detalle sigue el mismo criterio (efectivo con recibido, tarjeta/transferencia con monto a aplicar ≤ saldo); (2) entregar una orden `LISTA` con saldo > 0 se bloquea con alerta del monto pendiente en el propio detalle, y con saldo 0 pide confirmación antes de transitar a `ENTREGADA`; lista y detalle muestran la insignia derivada Pagada/Pendiente ($saldo) solo cuando hay pago registrado; (3) la fecha de entrega de una orden nueva se precarga en el servidor: mañana (domingo → lunes), miércoles ≥15:00 → viernes, y con más de 7 órdenes vivas de lavado creadas hoy (RECIBIDA/EN_PROCESO con línea `LAVADO`/`EXPRESS`) → hoy+2 saltando domingo —las reglas de +2 no se suman—; editable a mano y sin efecto en edición | Ajustes tras probar el prototipo; ver especificación §7.1, §11.1 y §14.2 | El campo «monto pagado» duplicaba lo que el cajero ya sabe (cuánto recibió); cobrar desde lo recibido y bloquear la entrega con saldo evita notas entregadas sin cobrar y folios entregados por error |
| ADR-062 | **Barcode del folio, estados por servicio escaneables, pago siempre visible y almacenamiento**: (1) el folio se imprime grande con etiqueta «Folio: …» y código de barras Code128 en las tres copias (PDF por rectángulos desde ZXing, ESC/POS con GS k), también en la vista previa F10 con el placeholder «SIN GUARDAR»; (2) cada servicio recorre RECIBIDO→EN_PROCESO→COMPLETADO→ENTREGADO por escaneo del folio en `/actualizar-estado` (avance granular auditado `SERVICIO_ESTADO`), sincronizando la orden (primer avance → EN_PROCESO, todos completados → LISTA fijando `completado_at`, todos entregados → ENTREGADA solo con saldo 0) y sin avanzar en CANCELADA; los atajos de un clic sincronizan en bloque; (3) el estado de pago se muestra siempre como **Pagada** o **Pendiente de Pagar ($saldo)** en lista, detalle, Panel y escaneo, y unificado en el ticket; (4) almacenamiento $2.00/día tras 15 días naturales desde `completado_at`: se muestra calculado, se persiste al intentar entregar (suma al saldo y bloquea hasta pagarlo) y solo el Administrador puede cancelarlo (auditoría `ALMACENAMIENTO_CANCELADO`); la leyenda verbatim va solo en CLIENTE; (5) el detalle reconstruye la cronología desde `evento_auditoria` en lenguaje llano, sin hashes | Ajustes tras probar el prototipo; ver especificación §7 (pago), §9, §11, §13 y §14.2 | El folio debe leerse de lejos y poder escanearse para avanzar el trabajo por servicio sin abrir cada orden; el almacenamiento ya estaba aceptado en la nota física y su cargo debe cobrarse antes de entregar, con salida de emergencia solo del administrador |

### 7.3 Estructura de paquetes

```
com.lavacontrol
├── identity
├── customer
├── catalog
├── order
├── payment
├── cash
├── supplier
├── expense
├── commission
├── costing
├── ticket
├── report
├── audit
├── backup
├── shared
└── LavaControlApplication
```

Cada módulo: `domain` (modelo/reglas), `application` (casos de uso), `infrastructure` (SQL, impresora, archivos), `web` (controladores Thymeleaf). Reglas con ArchUnit: `domain` no depende de Spring; `application` no depende de `infrastructure`; los módulos no acceden a repositorios internos de otros.

### 7.4 Topología local

```
[Navegador / modo kiosco]
        │ localhost
[Spring Boot + Thymeleaf] ── [SQLite WAL] ── [backups/ + disco externo]
        │
        ├── [Cola de impresión] ── [Impresora 80 mm USB]
        └── [Tarea programada] ── [VACUUM INTO] ── [respaldo local]

Fase posterior (no v1):
        └── [Tailscale / Cloudflare Tunnel] ── [Reportes solo lectura]
```

- La app escucha solo en `127.0.0.1`.
- **La v1 no necesita internet**: ni instalación, ni operación, ni respaldo.
- El respaldo y la impresión funcionan sin red.
- La PC puede apagarse sin afectar la operación local; al arrancar se recupera.
- El acceso remoto se diseña después, cuando el negocio tenga internet estable.

### 7.5 Rendimiento en el hardware objetivo

- JVM con heap acotado (propuesta 512–768 MB); sin Docker.
- UI server-rendered, HTMX y CSS ligero; sin frameworks JS pesados.
- Consultas paginadas e indexadas por folio, cliente, estado y fecha.
- SQLite con `busy_timeout`, `foreign_keys=ON`, WAL y `synchronous=FULL` (durabilidad ante corte).
- Sin trabajos en segundo plano pesados; respaldo diario fuera del horario pico.
- Metas: guardar/cobrar ≤ 2 s p95; búsqueda ≤ 500 ms; arranque ≤ 30 s; RSS ≤ 1.5 GB.

---

## 8. Experiencia de usuario y flujos

### 8.1 Navegación

- **Operador:** Nueva orden · Buscar/reimprimir · Entregar · Egresos de caja (proveedor/empleada) · Comisiones · Mi turno.
- **Administrador:** todo lo del operador + Panel del día · Catálogo · Promociones · Parámetros de domicilio · Clientes · Usuarios · Proveedores · Gastos operativos · **Tarjetas y pagos a tarjeta** · Costos y márgenes · Comisiones · Reportes (diario/semanal/mensual) · Cierre de caja · Auditoría.
- **Soporte:** Diagnóstico · Logs · Respaldos · Impresora. Sin dinero.
- **Consulta remota (fase posterior):** Reportes con filtros de fecha; solo lectura.

### 8.2 Flujo de captura

1. Buscar cliente por nombre/teléfono o crear nuevo (nombre y teléfono obligatorios; dirección opcional).
2. Agregar servicios: buscador, variante, cantidad o peso y, en lavado/secado, **número de cargas** (default 1). Precio y subtotal visibles. El sistema marca si la línea es elegible para la promoción de miércoles.
3. Si hay planchado, asignar empleada(s) y cantidad de piezas por empleada (normal/grande/extra-grande). La suma debe coincidir con la cantidad de la línea.
4. Resumen: subtotal, ahorro por promoción, domicilio calculado por km, IVA incluido, total, anticipo, saldo. La promoción solo se activa si es miércoles, el pago es total al recibir y el método es efectivo o transferencia. No hay campo de descuento manual.
5. Vista previa del ticket.
6. Guardar y cobrar; si se paga completo, la orden se bloquea para agregar servicios. Se crean la orden, el pago y los tres trabajos de impresión en una transacción; la impresión corre después. En Fase 1 no hay pago: la orden nace con anticipo 0 y saldo = total, y los tickets se generan al guardar salvo que haya costura sin autorizar.
7. Si la impresora falla, la orden queda guardada y se puede reintentar/reimprimir.

Atajos: F3 buscar cliente, F10 vista previa, F12 guardar/cobrar, Esc cancelar edición. Todo operable con teclado.

### 8.3 Flujo de entrega

1. Buscar por folio, cliente o teléfono.
2. Ver ítems, total, pagos y saldo.
3. Si hay saldo, cobrar antes de entregar; si no, bloquear la entrega.
4. Confirmar "cliente recibió todas las prendas"; registrar observaciones.
5. Estado ENTREGADA; la comisión ya se causó al terminar el planchado; se registra la entrega y la auditoría.

### 8.4 Flujo de comisiones

1. Seleccionar empleada y **día** (el corte de comisión es diario).
2. Ver piezas de planchado normales, grandes y extra-grandes terminadas, regla aplicada, comisión calculada, redondeo aplicado, comisiones ya pagadas y saldo del día.
3. Verificar el reparto si varias empleadas participaron en una misma nota.
4. Solicitar pago (operador) o autorizar (admin).
5. Registrar método y referencia; si es efectivo, afecta el turno.
6. Imprimir comprobante interno opcional.

### 8.5 Flujo de pago a proveedor

1. Seleccionar proveedor (catálogo o texto libre) y categoría (agua, bolsas, refacciones, reparaciones, insumos, otros).
2. Concepto, monto, método (efectivo, tarjeta de crédito, tarjeta de débito o transferencia) y referencia/comprobante. **No se vincula a una orden ni a un ticket.**
3. Registrar; afecta caja solo si es efectivo; si es tarjeta de crédito, aumenta el saldo de esa tarjeta. **No hay límite ni autorización por monto.**
4. Imprimir el recibo interno con concepto y monto; el proveedor firma. Guardar el ticket o comprobante del proveedor.
5. Auditoría.

### 8.6 Flujo de gasto operativo

1. El administrador elige categoría: luz, agua, gas, renta, internet, limpieza, insumos, mantenimiento u otro.
2. **Gas:** captura el **llenado** con cantidad (kg o litros) y monto del ticket; si cubre más de un mes, indica el periodo.
3. **Agua/luz:** captura periodo facturado y, opcionalmente, consumo (kWh, m³); si la factura es bimestral, el sistema la normaliza a mes.
4. Si es producto de limpieza, elige producto, cantidad y unidad; el sistema calcula costo unitario y promedio.
5. Monto, **método de pago** (efectivo, crédito, débito o transferencia; si es tarjeta, elegir del catálogo), proveedor/beneficiario, concepto y referencia.
6. Si es efectivo, afecta el turno y se imprime recibo para firma; si es tarjeta o transferencia, solo se registra en el estado de resultados.
7. Guardar; auditoría y actualización de costos del periodo.

### 8.6.1 Flujo de pago a tarjeta

1. Elegir tarjeta del catálogo; el sistema muestra cargos del periodo, pagos previos y **saldo actual**.
2. Capturar fecha, monto, método (efectivo, transferencia o débito) y referencia.
3. Si es efectivo, genera un movimiento de caja `PAGO_TARJETA` y entra al arqueo; **no es gasto**.
4. Confirmar; el saldo de la tarjeta baja y se registra en la conciliación del mes.
5. Auditoría.

### 8.7 Flujo de pago a empleada y retiro del administrador

1. **Comisión diaria:** elegir empleada y las piezas terminadas del día; el sistema calcula el total y el redondeo. Se paga **aunque la nota del cliente no esté pagada**.
2. **Sueldo semanal:** elegir empleada, periodo semanal y monto fijo.
3. **Anticipo u otro:** elegir empleada, concepto, monto y nota; queda pendiente de aplicar.
4. **Retiro del administrador:** monto y motivo. Es una salida de efectivo, **no un gasto**; se registra en el flujo de caja y en el reporte de retiros.
5. Todos afectan el turno si son en efectivo; se imprime comprobante interno.
6. Auditoría; el arqueo incluye estos movimientos.

### 8.8 Panel del día, costos y reportes

1. **Panel del día:** caja actual, servicios recibidos, **cargas**, ropa pendiente de planchar, pagos del día, **gastos con tarjeta** y ventas.
2. **Reportes semanales:** ventas contra gastos, efectivo neto, compras con tarjeta, pagos a tarjeta, comisiones, sueldos y retiros.
3. **Reportes mensuales:** servicios, kilos, **cargas**, ingresos, gastos por categoría y por método, costos fijos, **utilidad neta**, **flujo de efectivo**, **saldo por tarjeta** y comparación mes contra mes.
4. **Costos:** costo por carga y por kilo, margen por carga (5, 8 y 10 kg), punto de equilibrio en cargas y simulador de precio.
5. Exportar CSV; imprimir o guardar PDF.

### 8.9 Criterios UX medibles

- Orden típica: ≤ 10 clics y ≤ 2 minutos para un operador entrenado.
- 100% de campos obligatorios validados antes de guardar; mensajes en español.
- Reimpresión no duplica cobro en el 100% de los casos.
- Búsqueda de orden para entrega: ≤ 30 segundos.
- Contraste ≥ 4.5:1; texto base ≥ 14 px; navegación completa con teclado.
- Feedback "Procesando…" en ≤ 200 ms; la interfaz nunca queda bloqueada sin aviso.

---

## 9. Requisitos no funcionales

| Ámbito | Meta verificable |
|---|---|
| Rendimiento | Guardar/cobrar ≤ 2 s p95; búsqueda ≤ 500 ms; arranque ≤ 30 s; RSS ≤ 1.5 GB |
| Disponibilidad | 99.5% en horario; 100% de operación local sin internet |
| Recuperación | RPO ≤ 24 h (con recaptura por tickets); RTO ≤ 4 h; restauración probada mensualmente |
| Reportes | Panel del día ≤ 2 s; semanal/mensual ≤ 5 s con 10k órdenes; exportación CSV completa |
| Costos | Costo por kilo/carga reproducible; redondeo a centavos; parámetros versionados |
| Integridad | Transacciones ACID; folios únicos; auditoría append-only; reversos |
| Seguridad | RBAC; hash de contraseñas; CSRF; sesión ≤ 30 min; sin secretos en repo; respaldos cifrados |
| Auditabilidad | 100% de movimientos de dinero y estados con actor, hora y antes/después |
| Usabilidad | Flujos en español; teclado; ticket 80 mm legible |
| Mantenibilidad | Módulos con dependencias verificadas por ArchUnit; cobertura ≥ 80% en dominio/dinero |
| Portabilidad | Windows 11 principal; Java multi-plataforma; sin dependencia de Docker |

---

## 10. Roadmap y fases

> Estimación para un desarrollador senior con revisiones del arquitecto/revisor. Las semanas son rangos; no incluyen esperas del dueño para precios o reglas.

### Fase 0 — Decisiones y saneamiento (1 semana)

- [x] Aprobar este plan y cerrar las decisiones bloqueantes.
- [x] Alinear toolchain: Java 25, Boot 4.2.x estable, sin Modulith M1, sin docker-compose, sin Lombok.
- [x] Agregar dependencias: web, Thymeleaf, Security, JDBC, SQLite, validación, Actuator, pruebas.
- [x] Renombrar proyecto/paquete (`lava-control`, `com.lavacontrol`).
- [x] Actualizar los agentes (`developer`, `researcher`, `devops`) al stack real (SQLite/JDBC, sin JPA/PostgreSQL/Kafka; Windows offline, sin Docker).
- [x] Actualizar `AGENTS.md` y `README.md` con comandos reales.
- [x] Restringir el servidor a `127.0.0.1` (ADR-031).
- [ ] Spike de impresora 80 mm, **impresora PDF simulada** y spike de respaldo/restauración.
- [ ] Spike de instalación **offline** como servicio de Windows, sin internet.
- [x] Definir migraciones y esquema inicial vacío.

**Estado 2026-12-06:** baseline verificado. `.\gradlew.bat test` y `bootJar` pasan; la app arranca en `127.0.0.1`, `/login` responde 200 y `/actuator/health` responde `UP`; la IP de LAN no conecta.

**Salida:** la aplicación arranca, `./gradlew check` pasa, hay un ADR por cada decisión y los spikes están documentados.

### Fase 1 — Catálogo, clientes y órdenes (2–3 semanas)

> **Especificación técnica:** [`docs/FASE-1-ESPECIFICACION.md`](FASE-1-ESPECIFICACION.md). Define esquema `V1`, datos iniciales `V2`, cálculo, folio, estados, tickets, seguridad y criterios de aceptación.

- [x] Login/roles y primer administrador.
- [x] CRUD de clientes.
- [x] Catálogo y precios administrables; servicios iniciales.
- [x] Captura de orden, cálculo, snapshot de precios, estados y **número de cargas por línea de lavado/secado**.
- [x] Vista previa y cola de impresión; tres copias; adaptador PDF para pruebas.
- [x] Auditoría básica.
- [x] Pruebas unitarias de cálculo y estados; integración con SQLite.

**Salida:** se crea una orden, se calcula, se imprimen las tres copias y se consulta por folio; pruebas de reglas al 90%.

**Estado 2026-12-13:** Fase 1 completada en código (`.\gradlew.bat clean check` verde, 697 pruebas al cierre del corte de tickets y revisión independiente por subcorte). Pendiente operativo: validar el adaptador ESC/POS con la impresora física e instalar el paquete offline en la PC destino.

### Fase 2 — Cobros, caja y entrega (2 semanas)

- Pagos de clientes, anticipos, saldos, idempotencia.
- Promoción de miércoles y bloqueo de orden pagada al 100%.
- Calculadora de domicilio por kilómetros, parámetros configurables y mínimo de $30.
- Turnos de caja, movimientos, cierre y arqueo.
- Retiro de efectivo del administrador como salida de caja (no gasto).
- Entrega bloqueada por saldo; cancelaciones y devoluciones con autorización.
- Reportes de turno y ventas del día.
- Pruebas de concurrencia de folio, promoción y arqueo.

**Salida:** un turno completo se abre, cobra, cierra y cuadra; una orden de miércoles con pago total aplica la promoción; una entrega con saldo se bloquea; una devolución queda auditada.

### Fase 3 — Comisiones, proveedores, gastos y reportes (3 semanas)

- Comisión por pieza de planchado (normal, grande y extra-grande; valores en la lista de precios), redondeo hacia arriba a peso, reparto entre empleadas y causación al terminar el planchado.
- **Pago diario de comisiones** (aunque la nota no esté pagada), **sueldo semanal solo para Operadora 1 y Operadora 2** y anticipos con su efecto en caja.
- Proveedores y pagos sin vínculo a órdenes; recibo firmado y ticket del proveedor, sin umbral de efectivo.
- Gastos operativos: luz, agua, **gas por llenado (solo secadoras)**, renta ($4,000/mes), internet ($350/mes), limpieza e insumos; compras con cantidad y unidad.
- **Costos fijos recurrentes** y su normalización mensual.
- **Métodos de pago en gastos:** efectivo, tarjeta de crédito, tarjeta de débito y transferencia.
- **Catálogo de tarjetas, cargos con tarjeta y pagos a tarjeta**; saldo por tarjeta y conciliación.
- Panel del día: caja, servicios recibidos, **cargas**, ropa pendiente de planchar, pagos y **gastos con tarjeta**.
- Reportes semanales y mensuales; estado de resultados con **utilidad neta** separada del **flujo de efectivo**.
- **Costo por carga y por kilo**, margen por carga (5/8/10 kg), punto de equilibrio y simulador de precio.
- Exportación CSV.

**Salida:** una comisión se calcula y paga; un gasto operativo se captura con cualquier método y afecta la caja solo si es efectivo; una compra con tarjeta y su pago no se cuentan dos veces; el reporte mensual cuadra ingresos, gastos, utilidad neta, flujo de efectivo y saldo de tarjetas.

### Fase 4 — Respaldo local, PDF y empaquetado (2 semanas)

- Respaldo diario automático, cifrado y verificación; restauración documentada.
- Copia a disco externo/USB; sin nube.
- Pantalla de soporte: estado de respaldo, disco, versión, impresora, logs redactados.
- Impresora PDF simulada como contingencia y para pruebas.
- Instalador **offline** MSI/app-image, arranque automático, accesos directos, actualización y rollback.
- Prueba de restauración y de instalación en equipo limpio sin internet.

**Salida:** se instala en Windows sin internet, respalda y restaura; la operación diaria funciona sin red.

### Fase 5 — Endurecimiento y salida a producción (1–2 semanas)

- Revisión de seguridad y rendimiento con datos simulados (10k órdenes).
- UAT con personal real; validación de reportes, costos y arqueo con el dueño.
- Capacitación y manual operativo (captura, entrega, cierre, gastos, reportes, contingencia de impresora, recaptura).
- Piloto y hypercare.

**Salida:** UAT firmada, criterios de aceptación cumplidos, respaldo verificado y manual entregado.

### Fase 6 — Acceso remoto (fase posterior)

- Solo cuando el negocio tenga internet estable y la PC pueda quedar encendida.
- Consulta remota de solo lectura; sin exponer la base.
- Respaldo en nube opcional.

**Total estimado:** 10–14 semanas para la v1 local. La Fase 0 y los precios/reglas de comisión son dependencias duras; el acceso remoto no bloquea la v1.

---

## 11. Pruebas y calidad

- **Unitarias:** cálculo por kg con mínimo de 5 kg, secado sobre peso seco con precio $15/kg y mínimo de cobro **$75**, tamaños, planchado normal/grande/**extra-grande ($60 fijos)**, express, promoción de miércoles (elegible/no elegible, pago total/parcial, efectivo/transferencia vs tarjeta, cancelación), IVA incluido, redondeo, saldo, comisión **$5/$10/$30**, redondeo de comisión hacia arriba, reparto entre empleadas, comisión pagada tras cancelar después de planchar, **pago diario de comisión sin esperar el pago del cliente**, sueldo semanal solo Operadora 1 y Operadora 2, calculadora de domicilio (km, factor, rendimiento, gasolina, **margen 35%**, mínimo $30), costura con precio variable autorizado, gastos operativos y categorías, **llenado de gas**, **normalización bimestral de agua**, costos fijos, retiro del administrador (no gasto), **costo por carga con componente fijo + variable por kg**, **escenarios de 5/8/10 kg**, margen, punto de equilibrio en cargas, **gasto con tarjeta de crédito/débito**, **pago a tarjeta que no es gasto**, **saldo de tarjeta**, **utilidad neta vs flujo de efectivo**, arqueo, máquina de estados y cancelación aprobada.
- **Integración:** SQLite real en archivo temporal; migraciones; transacciones; rollback; folio único; concurrencia de escritura; respaldo/restauración; cuadre de caja con pagos a empleadas, gastos, pagos a tarjeta y retiros; **conciliación de tarjetas** (cargos vs pagos vs saldo); reportes diario/semanal/mensual contra movimientos.
- **Web/seguridad:** MockMvc; matriz de roles; CSRF; sesión; alta/desactivación de usuarios por el administrador; cancelación sin aprobación rechazada; gasto operativo solo administrador.
- **Impresión:** adaptador PDF que genera archivos por copia; adaptador simulado que captura bytes/texto; golden files; fallo de impresora y reintento; reimpresión sin duplicar.
- **Rendimiento:** 10k órdenes / 50k ítems; p95 de guardado, búsqueda y cierre.
- **Aceptación:** por rol y por las cuatro tareas del operador.
- **Calidad:** `./gradlew check`, ArchUnit, cobertura ≥ 80% global y ≥ 90% en dinero, escaneo de dependencias, revisión independiente antes de cada fase.

---

## 12. Operación, respaldo y recuperación

### 12.1 Instalación y arranque

- Instalador **offline** MSI o app-image con runtime Java incluido; no descarga nada.
- **Servicio de Windows** con cuenta dedicada; arranca antes del inicio de sesión.
- Acceso directo en escritorio/menú; navegador en modo kiosco al iniciar sesión.
- La app abre el navegador en `http://127.0.0.1:8080` (o el puerto configurado).
- Usuario de Windows estándar para operación; administrador solo para instalar/actualizar.
- Firewall: sin reglas de entrada; solo localhost.
- **Sin internet**: assets, fuentes y librerías empaquetados; sin CDN, sin telemetría.

### 12.2 Respaldo

| Aspecto | Definición |
|---|---|
| Frecuencia | Diario automático al cierre + manual |
| Consistencia | `VACUUM INTO` o API de backup de SQLite |
| Cifrado | Cifrado previo con clave fuera del equipo (DPAPI o contenedor cifrado) |
| Destino | Carpeta local + disco externo/USB rotativo; sin nube en v1 |
| Retención | 30 diarios + 12 mensuales |
| Verificación | Hash, tamaño, `PRAGMA integrity_check` |
| Alerta | El panel muestra "último respaldo"; si > 26 h, advertencia |
| Apagado | Checkpoint de WAL al cerrar; si la PC se apaga, el respaldo corre al siguiente arranque |
| Restauración | Procedimiento offline documentado; prueba mensual |

### 12.3 Recaptura desde tickets

1. Detectar pérdida (fallo de disco, corrupción, restauración fallida).
2. Recuperar la última copia válida si existe.
3. Revisar los tickets de control interno del periodo faltante.
4. Re-capturar órdenes y pagos con marca `RECAPTURADO` y fecha original.
5. Re-capturar pagos a proveedores, empleadas, gastos operativos y retiros desde comprobantes.
6. Cuadrar caja contra el cierre impreso del día.
7. Registrar el incidente en auditoría.

> Los tickets de control interno deben conservarse al menos el mismo periodo que la información financiera.

### 12.4 Riesgo de Windows 11 en hardware de 4.ª generación

Windows 11 exige oficialmente TPM 2.0, Secure Boot y CPU de 8.ª generación o superior. Un i5 de 4.ª generación queda fuera de soporte; si el equipo tiene Windows 11 instalado, probablemente fue con bypass. Consecuencias: actualizaciones no garantizadas, BitLocker/Device Encryption puede no estar disponible y fallos de controladores. **Verificar con `tpm.msc`, `msinfo32` y PC Health Check antes de comprometer la plataforma.** Contingencia: Windows 10 IoT/Enterprise LTSC o Linux; la app Java es portable. El respaldo diario y la recaptura son la red de seguridad.

---

## 13. Riesgos y mitigaciones

| Riesgo | Severidad | Mitigación |
|---|---|---|
| Cobros duplicados o descuadre de caja | Crítica | Idempotencia, movimientos inmutables, arqueo, auditoría, revisión admin |
| Pérdida de datos por fallo de SSD/corte de luz | Crítica | Respaldo diario, WAL + `synchronous=FULL`, UPS, recaptura, restauración probada |
| Permisos excesivos o cuentas compartidas | Crítica | RBAC, cuentas individuales, autorizaciones, sesión con timeout |
| Backup nunca restaurado | Alta | Prueba mensual, hash, integrity check, estado visible |
| Impresora 80 mm sin confirmación física | Alta | Cola reintentable, reimpresión marcada, contingencia, prueba con modelo real |
| Comisión pagada dos veces o mal repartida | Alta | Regla fija, suma de piezas = cantidad de la línea, lote auditado, autorización |
| Cancelación sin aprobación o devolución mal cuadrada | Alta | Flujo de aprobación del administrador, motivo obligatorio, reverso auditado |
| Ropa no reclamada | Media | Se guarda 1 mes y luego se dona; registrar fecha y destino al cancelar |
| Promoción aplicada sin pago total anticipado | Alta | Validación automática de día + pago al 100%; snapshot en la orden; pruebas |
| Precios desactualizados o mal capturados | Media | Catálogo con historial y snapshot por orden; revisión del administrador |
| Windows 11 no soportado en el hardware | Alta | Verificación y plan de contingencia (LTSC/Linux) |
| Internet intermitente o inexistente | Baja | v1 100% offline; instalación y respaldo local |
| Exposición remota | Alta | Fuera de la v1; cuando se implemente, túnel saliente, solo lectura, auditoría |
| PC apagada por tormenta o cierre | Media | Servicio arranca solo; respaldo al siguiente arranque; sin reportes remotos en v1 |
| Servicios (luz/agua) mezclados con la casa | Baja | Luz y agua tienen medidor independiente; el gas se controla por llenado y ticket |
| Cargas no registradas | Media | Costo por carga marcado como estimado; recordatorio al cerrar el día |
| Compras en volumen distorsionan el costo mensual | Media | Promedio móvil de 3 meses y reporte de compras |
| Retiro del dueño confundido con gasto | Alta | Reporte separado; invariante “retiro no es gasto” |
| Compra con tarjeta contada dos veces (compra + pago) | Alta | Gasto al devengarse; el pago a tarjeta no es gasto; invariante y pruebas |
| Saldo de tarjeta que no cuadra | Media | Conciliación mensual cargos vs pagos vs saldo; reporte por tarjeta |
| Cash flow confundido con utilidad | Alta | Reportes separados: utilidad neta, flujo de efectivo y saldo de tarjetas |
| Scope creep (inventario, CFDI, sucursales) | Media | Alcance MVP congelado; cambios por ADR |
| Bajo rendimiento en 8 GB | Media | Sin Docker, heap acotado, SSR, SQL indexado, pruebas en hardware real |
| PII y normativa (LFPDPPP) | Media | Minimización, cifrado de respaldos, redacción de logs, aviso de privacidad, retención |

---

## 14. Decisiones abiertas

### 14.1 Bloqueantes antes de Fase 1

**Resueltos con las respuestas del dueño (última ronda 2026-12-06):**

- ~~Lista de precios~~: `docs/LISTA-DE-PRECIOS.md` sin conflictos.
- ~~Secado~~: mínimo de cobro **$75** (5 kg × $15).
- ~~Comisión~~: **$5 normal / $10 grande / $30 extra-grande**; la extra-grande es precio fijo.
- ~~Domicilio~~: mantenimiento **35%** (×1.35).
- ~~Cobertor~~: $80 / $90 / $100 (individual / matrimonial / kingsize).
- ~~Tintorería~~: **no se ofrece por ahora**; se agrega en el futuro.
- ~~Costura~~: **disponible sin catálogo**; precio variable autorizado por el administrador.
- ~~Sueldos~~: solo **Operadora 1 y Operadora 2**; la planchadora solo comisión por pieza.
- ~~Gas~~: **solo secadoras**; se asigna 100% al secado.
- ~~Cargas~~: captura **por orden** (por línea, por defecto 1, editable).
- ~~Gastos fijos~~: renta $4,000 y **internet $350**; el resto varía cada mes.
- ~~Tarjetas~~: gastos con **crédito/débito** y **pagos a tarjeta**, con utilidad neta separada del efectivo.

**Pendientes que no bloquean la Fase 0 ni la Fase 1:**

1. **Impresora:** modelo exacto (USB confirmado); se prueba en Fase 0.
2. **% de luz asignado a lavado:** propuesta 70/30 entre lavado y secado; se ajusta con la primera factura real.
3. **Otros gastos fijos:** además de renta e internet, el dueño los irá indicando; el sistema permite agregarlos con periodicidad.
4. **Retención financiera:** confirmar 5 años.
5. **Tintorería futura:** definir artículos y precios cuando se active.

### 14.2 Decisiones con valor por defecto (se pueden ajustar)

| Tema | Valor propuesto |
|---|---|
| Nombre/paquete | `lava-control` / `com.lavacontrol` |
| Respaldo | Diario 21:00; 30 diarios + 12 mensuales |
| Caja | Un turno abierto por operador y por PC; umbral de diferencia $20 |
| Crédito a clientes | No en MVP |
| Entregas parciales | No en MVP |
| Promociones | Miércoles, solo lavado normal, pago total al recibir en efectivo o transferencia; $18/kg modificable; sin descuentos manuales |
| Domicilio | Fórmula (km × 4 / 8) × 24 × **1.35**; sin zonas; mínimo $30 |
| Secado | Se pesa ya seco; $15/kg; mínimo de cobro **$75** |
| Renta | $4,000/mes como costo fijo |
| Internet | $350/mes como costo fijo |
| Sueldos | Semanal fijo **solo Operadora 1 y Operadora 2**; comisión diaria por pieza para las tres |
| Comisiones | **$5 normal / $10 grande / $30 extra-grande**; redondeo hacia arriba; pago diario |
| Cargas | 1 por defecto por línea; editable; luz lavado 70% (propuesta) |
| Gas | 100% al secado |
| Tarjetas | Catálogo de tarjetas; gasto al comprar; pago a tarjeta no es gasto; saldo por tarjeta |
| Proveedores | Sin límite de efectivo; recibo firmado + ticket del proveedor |
| Cancelaciones | Solo con aprobación del administrador y motivo registrado |
| Usuarios | El administrador crea, desactiva y resetea contraseñas; sin cuentas compartidas |
| Empleadas | Operadora 1 y Operadora 2 con cuenta; la planchadora solo catálogo (plancha) |
| Ropa no reclamada | Se guarda 1 mes y luego se dona |
| Gastos operativos | Luz, agua, gas, renta, internet, limpieza, insumos y mantenimiento; captura el administrador |
| Costeo | Costo fijo por carga + variable por kg; renta, internet y sueldos como costos fijos; promedio móvil de 3 meses |
| Retiro del administrador | No es gasto; se reporta aparte del resultado |
| Reportes | Diario (caja/servicios/pendientes/pagos), semanal y mensual (ingresos, gastos, utilidad neta, flujo, tarjetas) |
| Restauración | Offline/asistida en MVP; UI guiada en fase posterior |
| Consulta remota | Fase posterior; solo reportes, sin escritura |
| Retención financiera | 5 años (a confirmar) |
| Facturación | Sin CFDI; ocasional desde la app del SAT |
| Proyecto | Mantener una sola sucursal/caja en MVP |

---

## 15. Criterios de aprobación y próximos pasos

Este plan se considera aprobado cuando el dueño confirme:

- [ ] Alcance MVP y exclusiones (v1 offline, sin remoto, sin tintorería).
- [ ] Reglas de negocio de la sección 5, incluidas gastos, tarjetas, costos y reportes.
- [ ] Stack y arquitectura de la sección 7.
- [ ] Roadmap y duración de la sección 10.
- [ ] Lista de precios cerrada (`docs/LISTA-DE-PRECIOS.md`).
- [ ] Decisiones bloqueantes de la sección 14.1.

Después de la aprobación:

1. Responder las decisiones bloqueantes.
2. Ejecutar Fase 0 (saneamiento del esqueleto, toolchain, agentes y spikes).
3. Congelar el alcance del MVP y abrir el primer ciclo de implementación.

> Cualquier cambio posterior de alcance, regla de dinero o arquitectura se registra como ADR y se revisa antes de implementarse.

---

## 16. Registro de decisiones del negocio

**2026-12-05**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Comisiones | 3 empleadas; el planchado se paga por pieza, costo fijo; pieza grande al doble | Sección 5.6, ADR-007, tablas `comision_*` |
| Precios | El dueño entregará la lista inicial; el sistema debe permitir modificarlos | Catálogo administrable y snapshot de precios |
| Proveedores | No se vinculan a tickets; son gastos de caja (agua, bolsas, refacciones, reparaciones) | Sección 5.5, sin `orden_id` en pagos a proveedores |
| Descuentos | No hay descuentos; hay promoción de miércoles con pago total anticipado | Sección 5.1.2, ADR-013 |
| Domicilio | Costo variable según distancia | Zonas de domicilio, ADR-014 (sustituido el 2026-12-06 por calculadora por km) |
| Secado | Se cobra por kilo | Servicio `POR_KG` |
| Ticket | Limpio & Liso Lavandería, Calle Ejemplo #000, Tel. 000 000 0000, "Nosotros lo hacemos por ti" | Encabezado del ticket |
| Impresora | Modelo por confirmar (Epson TM-T20IVL-002 en evaluación); ancho fijado en 80 mm y 48 columnas | Spike de driver y papel; ADR-050 |
| IVA / CFDI | IVA incluido, sin CFDI; facturación ocasional desde la app del SAT | Sin módulo fiscal |

**2026-12-06**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Comisión | $4.50 por pieza normal; grande ×2 ($9.00); redondeo hacia arriba a peso (superado en la séptima ronda: $5/$10/$30) | Sección 5.6, ADR-016 |
| Liquidación | Pago por nota completada y/o al final del día | Flujo 8.4 |
| Empleadas | Cada una con usuario y contraseña propios; responsable de su caja hasta el corte (ajustado el 2026-12-06: la planchadora sin caja no requiere cuenta) | Roles 3.1, sección 5.7, `empleado.usuario_id` |
| Promoción | Miércoles $18/kg, solo con pago total anticipado en efectivo o transferencia | Sección 5.1.2 |
| Domicilio | Sin zonas; calculadora con km de Google Maps, factor 4, 8 km/l, $24/l y 35% | Sección 5.1.3, ADR-014 |
| Precios | Solo el administrador los modifica; interfaz admin con auditoría | Sección 5.1, 5.1.1 |
| Proveedores | Pago en efectivo con recibo impreso (concepto y monto) firmado por el proveedor | Sección 5.5, ADR-017 |
| Tickets | Tres copias: cliente, control interno y canasta | Sección 5.8 |

**2026-12-06 — segunda ronda**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Domicilio | Mínimo de cobro $30 | Sección 5.1.3, 5.2 |
| Tintorería | Artículos fijos con precio de catálogo (pospuesto: no disponible por ahora) | Tipo `POR_ARTICULO`, sección 5.1.1 |
| Costura | Servicios con precio variable | Tipo `PRECIO_VARIABLE`, autorización admin |
| Empleadas | Operadora 1 y Operadora 2; el admin agrega/desactiva usuarios (tercera planchadora sin cuenta, definida en la tercera ronda) | Sección 5.6, 3.2 |
| Cancelaciones | Siempre aprobadas por el administrador; motivo (fallecimiento, ropa no reclamada) | Sección 5.3, ADR-018 |
| Proveedores | Sin límite de efectivo; recibo firmado + ticket del proveedor | Sección 5.5, ADR-020 |
| Impresora | USB confirmado; modelo pendiente | Ficha, Fase 0 |

**2026-12-06 — tercera ronda**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Tercera empleada | Solo plancha; no necesita acceso al sistema; se le paga por pieza | Sección 5.6, `empleado.usuario_id` opcional |
| Comisión al cancelar | Se paga sí o sí a quien planchó, aunque la orden se cancele | Sección 5.6, 5.3 |
| Ropa no reclamada | Se guarda 1 mes y luego se dona | Sección 5.3, glosario, riesgos |
| Impresora | USB confirmado; modelo pendiente | Fase 0 |

**2026-12-06 — cuarta ronda**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Tercera empleada | La planchadora; solo plancha, sin acceso al sistema | Sección 5.6, ficha |
| Secado | Se pesa ya seco; $15/kg; mínimo de cobro $70 (corregido a **$75** en la séptima ronda) | Sección 5.1, 5.2, glosario |
| Promoción | $18/kg actual, modificable por el administrador | Sección 5.1.2 |

**2026-12-06 — quinta ronda**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Internet | v1 100% local; el acceso remoto se pospone | ADR-021, alcance, topología |
| PC | Se apaga en tormentas o al cerrar; no es 24/7 | Servicio arranca solo; sin remoto en v1 |
| Impresora de pruebas | PDF simulado | ADR-022, Fase 0/1 |
| Reportes | Diario, semanal y mensual; caja, servicios, pendientes y pagos | Sección 5.13, 8.8 |
| Gastos operativos | Luz, agua, gas, renta, limpieza, insumos; captura el administrador | Sección 5.11, módulo `expense` |
| Costo por lavado | Agua + gas + luz + limpieza / kilos lavados (superado en la sexta ronda: se costea **por carga**) | Sección 5.12, módulo `costing` |
| Retiro del administrador | Es salida de caja, **no gasto** | ADR-024 |
| Optimización por derivada | Requiere elasticidad; se pospone | ADR-025, fase posterior |

**2026-12-06 — sexta ronda**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Medidores | Luz y agua con medidor independiente; gas sin medidor, por llenado y ticket | Sección 5.11, 5.12 |
| Pagos a empleadas | **Sueldo semanal** + **comisión diaria** por pieza, aunque la nota no esté pagada | Sección 5.6, 8.7 |
| Renta | **$4,000/mes**, costo fijo | Sección 5.11, 5.12, 14.2 |
| Costo por lavado | Se calcula **por carga** (1–10 kg), no solo por kilo; mínimo 5 kg por rentabilidad | Sección 5.12 |
| Existencias | Solo se registran compras, sin inventario | Sección 5.11 |
| Lista de precios | Capturada en `docs/LISTA-DE-PRECIOS.md` | Catálogo; conflictos resueltos en la séptima ronda |

**2026-12-06 — séptima ronda (cierre de precios y tarjetas)**

| Tema | Decisión del dueño | Impacto en el plan |
|---|---|---|
| Secado | Mínimo **$75** (5 kg × $15); el mínimo anterior de $70 era un error | Sección 5.1, 5.2, glosario |
| Comisión | **$5 normal / $10 grande / $30 extra-grande** | Sección 5.6, ADR-016 |
| Pieza extra-grande | Precio **fijo $60** al cliente y **$30** de comisión para sotanas, vestidos muy largos/grandes y manteles; **no es múltiplo** | Catálogo y comisiones |
| Domicilio | Mantenimiento **35%** (×1.35) | Sección 5.1.3 |
| Cobertor | $80 / $90 / $100 | Lista de precios |
| Tintorería | **No disponible por ahora**; se agregará en el futuro | Fuera de la v1; tipo `POR_ARTICULO` preparado |
| Costura | Disponible **sin catálogo**; precio variable autorizado | Sección 5.1 |
| Sueldos | Solo **Operadora 1 y Operadora 2**; la planchadora solo planchado por pieza | Sección 5.6 |
| Gas | **Solo secadoras**; 100% al secado | Sección 5.12 |
| Cargas | Captura **por orden**, por línea, default 1 | Sección 5.1, 8.2 |
| Gastos fijos | Renta $4,000 e **internet $350**; los demás varían | Sección 5.11 |
| **Tarjetas** | Gastos con **tarjeta de crédito/débito** y **pagos a la tarjeta**; utilidad neta separada del flujo de efectivo | Sección 5.11.1, ADR-029 |

**Pendiente de respuesta:** modelo de impresora; % de luz lavado (propuesta 70/30); otros gastos fijos que el dueño irá indicando; retención de 5 años.
