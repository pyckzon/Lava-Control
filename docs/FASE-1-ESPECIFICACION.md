# Especificación técnica — Fase 1

**Proyecto:** Lava-Control · **Versión:** 1.0 · **Fecha:** 2026-12-08
**Estado:** aprobada por el Architect; lista para implementación.
**Alcance:** catálogo, clientes, órdenes, cálculo, estados, tickets y auditoría.
**Fuente de verdad:** `docs/PLAN-MAESTRE.md` y `docs/LISTA-DE-PRECIOS.md`. Si hay
conflicto, mandan esos documentos y se corrige esta especificación.

---

## 1. Objetivo y límites

Al terminar la Fase 1 una operadora puede: entrar con su usuario, dar de alta
un cliente, capturar una orden con servicios del catálogo, ver el total
calculado, guardarla con folio, imprimir las tres copias y consultarla por
folio. El administrador puede administrar catálogo, precios, usuarios y
autorizar costura, y todo cambio queda auditado.

**Fuera de alcance de la Fase 1** (no implementar todavía):

- Devoluciones y caja (Fase 2). Los pagos con anticipo/saldo y la promoción
  de miércoles llegaron en el primer corte de Fase 2 (ADR-060, §7.1).
- Calculadora de domicilio (Fase 2); el servicio existe en catálogo, pero no
  se captura distancia.
- Caja, turnos, arqueo (Fase 2).
- Comisiones, sueldos, proveedores, gastos y tarjetas (Fase 3).
- Reportes, costo por carga, punto de equilibrio (Fase 3).
- Respaldo automático e instalación (Fase 4).
- Tintorería y consulta remota.

La orden se guarda con `anticipo_centavos = 0`, `saldo = total`,
`ahorro_promocion_centavos = 0` y `domicilio_centavos = 0`. Las columnas
existen desde `V1` para no migrar después, pero la lógica llega en Fase 2.

---

## 2. Arquitectura de módulos

Se respeta `docs/PLAN-MAESTRE.md` §7.3. Paquetes de la Fase 1:

```
com.lavacontrol
├── identity      usuarios, roles, login, setup, sesión
├── customer      clientes
├── catalog       servicios, variantes, precios, promoción (solo lectura en F1)
├── order         órdenes, líneas, cálculo, estados, folio
├── ticket        TicketDoc, adaptadores de impresión, cola
├── audit         evento_auditoria, hash encadenado
├── shared        dinero, peso, reloj, errores, configuración
└── LavaControlApplication
```

Reglas de dependencia (ArchUnit):

- `shared` no depende de ningún otro módulo de negocio.
- `audit` depende solo de `shared`.
- `customer` y `catalog` dependen de `shared` y `audit`.
- `ticket` depende de `shared` y `audit` —ADR-053; `audit` solo depende de
  `shared`, así que no hay ciclo—; **no** depende de `order` (recibe un
  `TicketDoc` ya construido y pide el folio por `TicketDocuments`,
  implementado en `order`). Estas reglas las verifica `ArquitecturaModulosTest`
  con ArchUnit.
- `order` depende de `shared`, `audit`, `customer`, `catalog`, `ticket` e
  `identity` (solo para el actor).
- `identity` depende de `shared` y `audit`.
- Nadie depende de `order` en la Fase 1.
- El dominio no importa `org.springframework.web`, `org.thymeleaf` ni
  `jakarta.servlet`. Los controladores viven en `*.web`.

Sin JPA, sin Lombok, sin MapStruct. Inyección por constructor. SQL explícito
con `JdbcClient`.

---

## 3. Convenciones de datos

| Tema | Regla |
|---|---|
| Identificadores | `INTEGER PRIMARY KEY AUTOINCREMENT`; nunca se reutiliza un id |
| Dinero | `INTEGER` en centavos; `long` en Java; nunca `float`/`double` |
| Peso | `INTEGER` en gramos; `long` en Java |
| Booleanos | `INTEGER` 0/1 con `CHECK (col IN (0,1))` |
| Fechas-hora | `INTEGER` epoch **UTC** en milisegundos (`*_at`) |
| Fechas de negocio | `TEXT` `YYYY-MM-DD` en `America/Mexico_City` |
| Zona horaria | `ZoneId.of("America/Mexico_City")`; nunca la del sistema |
| Texto | UTF-8; `username` con `COLLATE NOCASE` |
| Borrado | Lógico (`activo = 0`); las tablas financieras y de auditoría no admiten DELETE |
| Redondeo | Mitad hacia arriba, solo en la última operación de cada línea |

`shared` expone `Dinero` (centavos) y `Peso` (gramos) como tipos inmutables
con operaciones explícitas. Está prohibido sumar `long` sueltos en el dominio
de dinero.

---

## 4. Esquema `V1__esquema_fase1.sql`

Todas las tablas de la Fase 1. No se crean tablas de fases futuras.

```sql
CREATE TABLE usuario (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    username        TEXT    NOT NULL COLLATE NOCASE UNIQUE,
    password_hash   TEXT    NOT NULL,
    nombre          TEXT    NOT NULL,
    rol             TEXT    NOT NULL CHECK (rol IN ('OPERADOR','ADMINISTRADOR','SOPORTE')),
    activo          INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    creado_at       INTEGER NOT NULL,
    actualizado_at  INTEGER NOT NULL
);

CREATE TABLE empleado (
    id               INTEGER PRIMARY KEY AUTOINCREMENT,
    nombre           TEXT    NOT NULL,
    usuario_id       INTEGER REFERENCES usuario(id),
    es_comisionista  INTEGER NOT NULL DEFAULT 0 CHECK (es_comisionista IN (0,1)),
    recibe_sueldo    INTEGER NOT NULL DEFAULT 0 CHECK (recibe_sueldo IN (0,1)),
    activo           INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    creado_at        INTEGER NOT NULL
);
CREATE UNIQUE INDEX ux_empleado_usuario
    ON empleado(usuario_id) WHERE usuario_id IS NOT NULL;

CREATE TABLE cliente (
    id                    INTEGER PRIMARY KEY AUTOINCREMENT,
    nombre                TEXT    NOT NULL,
    telefono              TEXT,
    telefono_normalizado  TEXT,
    direccion             TEXT,
    notas                 TEXT,
    frecuente             INTEGER NOT NULL DEFAULT 0 CHECK (frecuente IN (0,1)),
    activo                INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    creado_at             INTEGER NOT NULL,
    actualizado_at        INTEGER NOT NULL
);
CREATE INDEX ix_cliente_nombre ON cliente(nombre);
CREATE INDEX ix_cliente_telefono ON cliente(telefono_normalizado);

CREATE TABLE servicio (
    id                    INTEGER PRIMARY KEY AUTOINCREMENT,
    codigo                TEXT    NOT NULL UNIQUE,
    nombre                TEXT    NOT NULL,
    tipo_calculo          TEXT    NOT NULL CHECK (tipo_calculo IN (
                              'POR_KG','POR_TAMANO','POR_PIEZA',
                              'POR_PIEZA_GRANDE','POR_ARTICULO',
                              'PRECIO_VARIABLE','DOMICILIO_KM')),
    minimo_gramos         INTEGER NOT NULL DEFAULT 0 CHECK (minimo_gramos >= 0),
    minimo_centavos       INTEGER NOT NULL DEFAULT 0 CHECK (minimo_centavos >= 0),
    requiere_autorizacion INTEGER NOT NULL DEFAULT 0 CHECK (requiere_autorizacion IN (0,1)),
    permite_promocion     INTEGER NOT NULL DEFAULT 0 CHECK (permite_promocion IN (0,1)),
    activo                INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    orden                 INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE servicio_variante (
    id                        INTEGER PRIMARY KEY AUTOINCREMENT,
    servicio_id               INTEGER NOT NULL REFERENCES servicio(id),
    nombre                    TEXT    NOT NULL,
    precio_centavos           INTEGER NOT NULL CHECK (precio_centavos >= 0),
    precio_comision_centavos  INTEGER CHECK (precio_comision_centavos >= 0),
    es_grande                 INTEGER NOT NULL DEFAULT 0 CHECK (es_grande IN (0,1)),
    es_extra_grande           INTEGER NOT NULL DEFAULT 0 CHECK (es_extra_grande IN (0,1)),
    unidades_tramo            INTEGER NOT NULL DEFAULT 1 CHECK (unidades_tramo > 0),
    activo                    INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    UNIQUE (servicio_id, nombre)
);

-- V7: tramos de precio por cantidad (ADR-049).
CREATE TABLE servicio_tramo (
    id                     INTEGER PRIMARY KEY AUTOINCREMENT,
    servicio_id            INTEGER NOT NULL REFERENCES servicio(id),
    desde                  INTEGER NOT NULL CHECK (desde >= 1),
    hasta                  INTEGER NOT NULL CHECK (hasta >= desde),
    precio_total_centavos  INTEGER NOT NULL CHECK (precio_total_centavos > 0),
    activo                 INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    orden                  INTEGER NOT NULL DEFAULT 0,
    UNIQUE (servicio_id, desde)
);

CREATE TABLE promocion (
    id                              INTEGER PRIMARY KEY AUTOINCREMENT,
    nombre                          TEXT    NOT NULL,
    dia_semana                      INTEGER NOT NULL CHECK (dia_semana BETWEEN 1 AND 7),
    servicio_id                     INTEGER NOT NULL REFERENCES servicio(id),
    precio_promocional_kg_centavos  INTEGER NOT NULL CHECK (precio_promocional_kg_centavos >= 0),
    requiere_pago_anticipado        INTEGER NOT NULL DEFAULT 1 CHECK (requiere_pago_anticipado IN (0,1)),
    vigente_desde                   TEXT    NOT NULL,
    vigente_hasta                   TEXT,
    activo                          INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1))
);
CREATE UNIQUE INDEX ux_promocion_activa
    ON promocion(servicio_id, dia_semana) WHERE activo = 1;

CREATE TABLE secuencia_folio (
    anio           INTEGER PRIMARY KEY,
    ultimo_numero  INTEGER NOT NULL DEFAULT 0 CHECK (ultimo_numero >= 0)
);

CREATE TABLE orden (
    id                        INTEGER PRIMARY KEY AUTOINCREMENT,
    folio                     TEXT    NOT NULL UNIQUE,
    cliente_id                INTEGER NOT NULL REFERENCES cliente(id),
    estado                    TEXT    NOT NULL CHECK (estado IN (
                                  'RECIBIDA','EN_PROCESO','LISTA','ENTREGADA','CANCELADA')),
    creado_at                 INTEGER NOT NULL,
    actualizado_at            INTEGER NOT NULL,
    fecha_entrega_estimada    TEXT,
    subtotal_centavos         INTEGER NOT NULL DEFAULT 0 CHECK (subtotal_centavos >= 0),
    promocion_id              INTEGER REFERENCES promocion(id),
    ahorro_promocion_centavos INTEGER NOT NULL DEFAULT 0 CHECK (ahorro_promocion_centavos >= 0),
    domicilio_metros          INTEGER CHECK (domicilio_metros IS NULL OR domicilio_metros >= 0),
    domicilio_detalle         TEXT,
    domicilio_centavos        INTEGER NOT NULL DEFAULT 0 CHECK (domicilio_centavos >= 0),
    iva_centavos              INTEGER NOT NULL DEFAULT 0 CHECK (iva_centavos >= 0),
    total_centavos            INTEGER NOT NULL DEFAULT 0 CHECK (total_centavos >= 0),
    anticipo_centavos         INTEGER NOT NULL DEFAULT 0 CHECK (anticipo_centavos >= 0),
    saldo_centavos            INTEGER NOT NULL DEFAULT 0 CHECK (saldo_centavos >= 0),
    turno_id                  INTEGER,
    creado_por                INTEGER NOT NULL REFERENCES usuario(id),
    version                   INTEGER NOT NULL DEFAULT 0,
    notas                     TEXT
);
CREATE INDEX ix_orden_cliente ON orden(cliente_id);
CREATE INDEX ix_orden_estado ON orden(estado);
CREATE INDEX ix_orden_creado ON orden(creado_at);

CREATE TABLE orden_item (
    id                       INTEGER PRIMARY KEY AUTOINCREMENT,
    orden_id                 INTEGER NOT NULL REFERENCES orden(id),
    linea                    INTEGER NOT NULL CHECK (linea > 0),
    servicio_id              INTEGER NOT NULL REFERENCES servicio(id),
    variante_id              INTEGER REFERENCES servicio_variante(id),
    descripcion              TEXT    NOT NULL,
    cantidad                 INTEGER NOT NULL DEFAULT 1 CHECK (cantidad > 0),
    peso_gramos              INTEGER NOT NULL DEFAULT 0 CHECK (peso_gramos >= 0),
    peso_facturable_gramos   INTEGER NOT NULL DEFAULT 0 CHECK (peso_facturable_gramos >= 0),
    cargas                   INTEGER NOT NULL DEFAULT 1 CHECK (cargas > 0),
    precio_unitario_centavos INTEGER NOT NULL CHECK (precio_unitario_centavos >= 0),
    multiplicador            INTEGER NOT NULL DEFAULT 1 CHECK (multiplicador > 0),
    subtotal_centavos        INTEGER NOT NULL CHECK (subtotal_centavos >= 0),
    iva_centavos             INTEGER NOT NULL DEFAULT 0 CHECK (iva_centavos >= 0),
    promocion_aplicada       INTEGER NOT NULL DEFAULT 0 CHECK (promocion_aplicada IN (0,1)),
    ahorro_centavos          INTEGER NOT NULL DEFAULT 0 CHECK (ahorro_centavos >= 0),
    autorizado_por           INTEGER REFERENCES usuario(id),
    observaciones            TEXT,
    UNIQUE (orden_id, linea)
);
CREATE INDEX ix_item_orden ON orden_item(orden_id);

CREATE TABLE ticket_impresion (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    orden_id        INTEGER NOT NULL REFERENCES orden(id),
    copia           TEXT    NOT NULL CHECK (copia IN ('CLIENTE','CONTROL','CANASTA')),
    estado          TEXT    NOT NULL CHECK (estado IN ('PENDIENTE','EN_PROCESO','IMPRESO','FALLIDO')),
    intentos        INTEGER NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    claimado_at     INTEGER,
    impreso_at      INTEGER,
    usuario_id      INTEGER NOT NULL REFERENCES usuario(id),
    reimpresion_de  INTEGER REFERENCES ticket_impresion(id),
    creado_at       INTEGER NOT NULL
);
CREATE UNIQUE INDEX ux_ticket_original
    ON ticket_impresion(orden_id, copia) WHERE reimpresion_de IS NULL;
CREATE INDEX ix_ticket_pendiente ON ticket_impresion(estado);

CREATE TABLE evento_auditoria (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    entidad       TEXT    NOT NULL,
    entidad_id    TEXT    NOT NULL,
    accion        TEXT    NOT NULL,
    actor_id      INTEGER REFERENCES usuario(id),
    ocurrido_at   INTEGER NOT NULL,
    antes         TEXT,
    despues       TEXT,
    hash_anterior TEXT    NOT NULL,
    hash_actual   TEXT    NOT NULL
);
CREATE INDEX ix_auditoria_entidad ON evento_auditoria(entidad, entidad_id);
CREATE INDEX ix_auditoria_fecha ON evento_auditoria(ocurrido_at);

CREATE TRIGGER tr_auditoria_no_update
BEFORE UPDATE ON evento_auditoria
BEGIN
    SELECT RAISE(ABORT, 'evento_auditoria es append-only');
END;

CREATE TRIGGER tr_auditoria_no_delete
BEFORE DELETE ON evento_auditoria
BEGIN
    SELECT RAISE(ABORT, 'evento_auditoria es append-only');
END;
```

Notas:

- `foreign_keys` se activa desde la URL JDBC (`foreign_keys=on`), no con un
  `PRAGMA` dentro de la migración: Flyway ejecuta cada migración en una
  transacción y el pragma sería un no-op.
- `orden.turno_id` queda sin FK hasta que exista `turno_caja` en Fase 2.
- `orden_item.autorizado_por` queda `NULL` solo en las líneas cuyo servicio
  requiere autorización (costura); las demás se firman con el usuario que
  creó la orden, para que la guarda de `EN_PROCESO` no dependa de cambios
  futuros del catálogo (ADR-051).
- `orden_item.peso_facturable_gramos` guarda el peso usado en el cálculo
  (por ejemplo 5000 cuando el cliente trae 3 kg de lavado).
- Los `CHECK` de dinero y peso son la última red; la validación principal
  está en el dominio.

---

## 5. Datos iniciales `V2__catalogo_inicial.sql`

Se cargan con `INSERT ... SELECT` sobre `servicio.codigo` para no depender de
ids. Los precios son los de `docs/LISTA-DE-PRECIOS.md`; el administrador puede
cambiarlos después.

`V2` carga **solo lo que se puede cobrar** en Fase 1. `V4__catalogo_solo_vendible.sql`
desactiva `DOMICILIO`, que todavía no es seleccionable. Un servicio sin precio no
se ofrece al operador (ADR-046, §5.4).

### 5.1 Servicios

| `codigo` | Nombre | Tipo | Mín. gramos | Mín. centavos | Promoción |
|---|---|---|---:|---:|---|
| `LAVADO` | Lavado de ropa | `POR_KG` | 5000 | 0 | Sí |
| `EXPRESS` | Lavado express | `POR_KG` | 5000 | 0 | No |
| `SECADO` | Secado | `POR_KG` | 0 | 7500 | No |
| `EDREDON` | Edredón | `POR_TAMANO` | 0 | 0 | No |
| `EDRECOLCHA` | Edrecolcha | `POR_TAMANO` | 0 | 0 | No |
| `COBERTOR` | Cobertor | `POR_TAMANO` | 0 | 0 | No |
| `TENIS` | Tenis | `POR_PIEZA` | 0 | 0 | No |
| `CHAMARRA` | Chamarra | `POR_PIEZA` | 0 | 0 | No |
| `ALMOHADA` | Almohada | `POR_PIEZA` | 0 | 0 | No |
| `TAPETE` | Tapete pequeño | `POR_PIEZA` | 0 | 0 | No |
| `MOCHILA` | Mochila | `POR_PIEZA` | 0 | 0 | No |
| `PLANCHADO` | Planchado | `POR_PIEZA_GRANDE` (con tramos) | 0 | 0 | No |
| `PLANCHADO_ESPECIAL` | Planchado especial | `POR_PIEZA` | 0 | 0 | No |
| `COSTURA` | Costura | `PRECIO_VARIABLE` | 0 | 0 | No |
| `DOMICILIO` | Servicio a domicilio | `DOMICILIO_KM` | 0 | 3000 | No |

`COSTURA.requiere_autorizacion = 1`. `LAVADO.permite_promocion = 1`.
`DOMICILIO` se carga para Fase 2 y `V4` lo deja inactivo: **no es seleccionable
en Fase 1** y el dominio lo rechaza. `POR_ARTICULO` no se usa ni se carga;
tintorería se modela como `POR_PIEZA` (§5.4).

### 5.2 Variantes y precios

| Servicio | Variante | Precio | Comisión | Grande | Extra-grande |
|---|---|---:|---:|---:|---:|
| Lavado de ropa | Normal | 2000 /kg | — | 0 | 0 |
| Lavado express | Normal | 3000 /kg | — | 0 | 0 |
| Secado | Normal | 1500 /kg | — | 0 | 0 |
| Edredón | Individual / Matrimonial / Kingsize | 9000 / 11000 / 12000 | — | 0 | 0 |
| Edrecolcha | Individual / Matrimonial / Kingsize | 8000 / 9000 / 10000 | — | 0 | 0 |
| Cobertor | Individual / Matrimonial / Kingsize | 8000 / 9000 / 10000 | — | 0 | 0 |
| Tenis | Único | 10000 | — | 0 | 0 |
| Chamarra | Único | 10000 | — | 0 | 0 |
| Almohada | Chica / Grande | 6000 / 8000 | — | 0 | 0 |
| Tapete pequeño | Único | 6000 | — | 0 | 0 |
| Mochila | Único | 9000 | — | 0 | 0 |
| Planchado | Normal | — (tramo, §5.6) | 500 | 0 | 0 |
| Planchado | Grande | — (tramo, §5.6) | 1000 | 1 | 0 |
| Planchado especial | Único | 6000 | 3000 | 0 | 0 |

`V7` desactiva la variante `Extra-grande` de Planchado: su función la cubre el
servicio **Planchado especial**, que se cobra por pieza y no entra en los
tramos. Las variantes `Normal` y `Grande` de Planchado no llevan precio propio:
el precio sale del tramo que corresponda a las unidades de la orden (§5.6).

Costura y domicilio no llevan variantes.

### 5.3 Empleadas y promoción

- `empleado`: `Empleada 1` (`es_comisionista=1`, `recibe_sueldo=1`), `Empleada 2`
  (igual), `Empleada 3` (`es_comisionista=1`, `recibe_sueldo=0`). Son nombres
  genéricos a propósito: el administrador los renombra con los reales en su
  instalación (ADR-045). Sin `usuario_id`; el administrador las vincula cuando
  cree sus cuentas.
- `promocion`: "Miércoles $18/kg", `dia_semana = 3` (ISO-8601: lunes = 1),
  `servicio_id = LAVADO`, `precio_promocional_kg_centavos = 1800`,
  `requiere_pago_anticipado = 1`, `vigente_desde = '2026-01-01'`, activa.
  La promoción **no se aplica** en Fase 1; solo queda configurada.

### 5.4 Catálogo administrable (ADR-046)

El administrador administra el catálogo en `/catalogo`; el operador solo lo usa
a través de la captura de la orden.

**Regla de venta.** Un servicio aparece en el selector de líneas solo si:

1. está `activo = 1`, y
2. tiene al menos una variante `activo = 1` con `precio_centavos > 0`, **o**
   tiene al menos un tramo `activo = 1` con `precio_total_centavos > 0`
   (§5.6), o su `tipo_calculo` es `PRECIO_VARIABLE` (costura).

Cualquier otro caso es un **borrador**: se ve en `/catalogo`, no se puede
seleccionar y la captura no lo muestra. Es la defensa contra vender a precio
cero por un catálogo a medio configurar.

**Alta.** El administrador crea servicios de tipo `POR_KG`, `POR_TAMANO`,
`POR_PIEZA`, `POR_PIEZA_GRANDE` y `PRECIO_VARIABLE`, con sus variantes y precios.
El `codigo` se deriva del nombre (mayúsculas, sin acentos ni espacios, máximo 40
caracteres, con sufijo numérico si choca) y no se edita después. `DOMICILIO_KM` y
`POR_ARTICULO` no se pueden crear ni activar desde la interfaz: aparecen como no
disponibles en esta versión, con el motivo.

**Tintorería.** No necesita tipo nuevo: cada artículo (traje, saco, vestido,
abrigo…) es un servicio `POR_PIEZA` con variante `Único`. Cuando el dueño fije
sus precios, el administrador los agrega desde la pantalla y quedan vendibles en
el acto, sin recompilar.

**Baja.** Servicios y variantes no se borran: se desactivan. Lo desactivado
desaparece de la captura y sigue visible en el historial, que guarda snapshot de
nombre y precio.

**Validación.** Nombre de 1 a 60 caracteres; precio entre 0 y 100 000 centavos
($1 000); la comisión no puede superar el precio; `minimo_gramos` y
`minimo_centavos` no negativos. Activar un servicio sin precio válido responde
**422** con el motivo; el borrador se guarda igual.

### 5.5 Clientes (ADR-047)

- Operador y Administrador **crean y editan** clientes; Soporte no los ve.
- Campos: `nombre` (obligatorio, 1–80), `telefono` y `direccion`
  (**opcionales**; ADR-058) y `notas` (opcional).
- **Teléfono exacto (ADR-058):** si viene informado debe tener
  **exactamente 10 dígitos** `[0-9]{10}` —se rechazan9 o11 y cualquier
  letra, símbolo, espacio, guion o paréntesis— con el error junto al campo
  («Escriba un teléfono de 10 dígitos, sin espacios ni símbolos.»). Se
  valida **tal cual viene**, sin autocorregir: no se quitan caracteres en
  silencio. Vacío = sin teléfono. La **búsqueda** no cambia: sigue
  normalizando a dígitos y tolerando parciales y otras formas de escribirlo.
- `telefono_normalizado` son solo los dígitos del teléfono. Es la clave de
  búsqueda junto con `nombre_normalizado`, que guarda el nombre sin acentos, en
  minúsculas y con los espacios colapsados (ADR-048): `lower()` de SQLite no
  quita acentos. Ambas columnas las calcula **siempre** la aplicación al crear o
  editar; `V6` recalcula una vez las filas que dejó el backfill de `V5`.
- **Búsqueda:** por nombre o teléfono, insensible a mayúsculas y acentos; por
  teléfono compara los últimos dígitos normalizados. Compara con `instr()`
  (literal), así que `%` y `_` no son comodines. Devuelve como máximo 20
  resultados, activos primero.
- **Alta en línea en `/ordenes/nueva`:** el bloque de cliente es un buscador
  (HTMX, sin recargar) con formulario de alta. Al guardar, el cliente se registra
  con `CLIENTE_CREADO` **en su propia transacción** y queda seleccionado en la
  orden. Si el operador abandona la orden, el cliente permanece: es preferible un
  cliente sin órdenes a perder la captura.
- **Teléfono duplicado:** si ya existe un cliente activo con el mismo
  `telefono_normalizado`, se muestran las coincidencias y se pide confirmación
  explícita ("Usar este cliente" / "Crear de todos modos"). No es un bloqueo: una
  casa comparte teléfono. La misma regla aplica al **editar** el teléfono: se
  avisa salvo que el cliente sea el mismo. **Solo aplica si hay teléfono**:
  vacío no consulta duplicados (ADR-058).
- **Datos del cliente desde el domicilio (ADR-058):** si al agregar o
  actualizar el domicilio el cliente elegido no tiene dirección o teléfono de
  10 dígitos, el panel muestra los campos «Domicilio del cliente» y «Teléfono
  del cliente (10 dígitos)» precargados y el botón **«Guardar datos del
  cliente»**, que valida y persiste con `ClienteService.editar` —misma
  auditoría `CLIENTE_EDITADO`— **antes** de calcular el costo; los km
  tecleados no se pierden. Sin cliente elegido, el panel avisa primero
  «Elija un cliente…». El alta rápida de `/ordenes/nueva` se despliega
  **inmediatamente debajo de su botón**, dentro del bloque de cliente, y al
  crear o elegir cliente el foco salta al primer botón de servicio.
- **Edición:** cada cambio deja `CLIENTE_EDITADO` con antes/después.
- **Baja:** desactivar es **solo del administrador**; el cliente desaparece de la
  búsqueda pero sus órdenes lo siguen mostrando. No se borra nunca.
- **Cliente inactivo:** no acepta órdenes nuevas: el alta sobre un cliente
  desactivado se rechaza; sus órdenes existentes siguen visibles.

### 5.6 Planchado por tramos (ADR-049)

Planchado no se cobra por pieza suelta sino por **tramos de unidades**. Las
unidades de una línea son `cantidad × unidades_tramo`, con `unidades_tramo = 1`
para Normal y `2` para Grande. El tramo se busca con la **suma de unidades de
todas las líneas de Planchado de la orden**, no línea por línea.

| Unidades | Precio total |
|---:|---:|
| 1 | $15.00 |
| 2 | $30.00 |
| 3 | $45.00 |
| 4 | $60.00 |
| 5 | $75.00 |
| 6 | $70.00 |
| 7 | $85.00 |
| 8 | $100.00 |
| 9 | $115.00 |
| 10 | $120.00 |
| 11 | $135.00 |
| 12 | $120.00 |

- La tabla **no es monótona**: 10 unidades cuestan $120 y 11 cuestan $135; 12
  vuelve a $120. Es intencional (docena). El validador exige tramos contiguos,
  sin huecos ni solapes, pero **no** que el precio crezca.
- **13 unidades o más:** cada docena completa a $120 y el resto con la tabla.
  13 → $135, 24 → $240, 25 → $255.
- **Planchado especial** es un servicio `POR_PIEZA` aparte: $60 al cliente y $30
  de comisión por pieza. **No** cuenta para el tramo: 5 normales + 1 especial =
  $75 + $60 = $135.
- La comisión del planchado normal es lineal por unidad: $5 por unidad. Una
  prenda Grande paga $10 porque son 2 unidades. El descuento del tramo **no**
  reduce la comisión.
- Los tramos son del servicio y los administra solo el administrador en
  `/catalogo` (§5.4). Un servicio con tramos es vendible si tiene al menos un
  tramo activo con precio > 0, aunque sus variantes no lleven precio propio.
- `V7` crea `servicio_tramo` y `servicio_variante.unidades_tramo`, carga los 12
  tramos, desactiva la variante `Extra-grande` y crea `PLANCHADO_ESPECIAL`.

---

## 6. Configuración inicial: negocio y primer administrador

No hay usuario semilla, ni contraseña por defecto, ni datos del negocio en el
repositorio. **La identidad del negocio es un dato, no configuración**
(ADR-045): se captura en el primer arranque y vive en la tabla `negocio`.

```sql
CREATE TABLE negocio (
    id             INTEGER PRIMARY KEY CHECK (id = 1),
    nombre         TEXT    NOT NULL,
    direccion      TEXT    NOT NULL,
    telefono       TEXT    NOT NULL,
    lema           TEXT,
    actualizado_at INTEGER NOT NULL
);
```

1. `GET /setup`: si `SELECT COUNT(*) FROM usuario` es 0, muestra un formulario
   con dos bloques: **datos del negocio** (`nombreNegocio`, `direccion`,
   `telefono`, `lema`) y **primer administrador** (`nombre`, `username`,
   `password`, `confirmacion`). El `username` se **precarga con `admin`**
   (sugerencia editable, no una cuenta existente) y la pantalla advierte que
   **no existe ninguna cuenta** hasta completar el formulario: no hay
   usuario semilla ni contraseña por defecto (ADR-035 y ADR-054). Si ya hay
   usuarios, responde **404**.
2. `POST /setup`: valida ambos bloques y, en una sola transacción, inserta la
   fila `negocio` (id = 1) y crea el `ADMINISTRADOR`, registra `SETUP_ADMIN` y
   redirige a `/login?setup=ok`. Si un bloque es inválido, no se escribe nada:
   ni negocio ni usuario.
3. `nombre`, `direccion` y `telefono` son obligatorios (recortados); `lema` es
   opcional. El teléfono debe ser **exactamente 10 dígitos** `[0-9]{10}`,
   sin espacios ni símbolos, validado tal cual viene (ADR-058; el mismo
   criterio que el teléfono del cliente, ver §5.5). `username` (3–32,
   `[a-z0-9._-]`), nombre de la persona y
   confirmación coincidente siguen la política de credenciales única. La
   contraseña pide **8 caracteres mínimo** para el Administrador y **5** para
   Operador y Soporte (ADR-054), siempre distinta del username; sin reglas de
   símbolos ni de mayúsculas. El setup siempre valida contra el mínimo del
   Administrador.
4. Si dos peticiones simultáneas intentan crear el primer usuario, la que pierde
   la carrera dentro de la transacción recibe **409** y no crea nada. Una vez
   confirmado el primer usuario, cualquier `GET` o `POST` posterior a `/setup`
   responde **404**.
5. Después del setup, los datos del negocio se editan en `/negocio` (solo
   Administrador) y cada cambio deja `NEGOCIO_EDITADO` con antes/después.
6. Mientras no exista la fila `negocio`, las pantallas usan un nombre neutro
   (`Lava-Control`) y los campos vacíos; nunca fallan.

La contraseña se guarda con BCrypt (fuerza 12). Nunca se registra en logs.

---

## 7. Cálculo de la orden

Todo el cálculo es de servidor y determinista. El cliente solo manda
servicio, variante, cantidad, peso y cargas; **nunca** precios ni totales.

### 7.1 Fórmulas

```
roundHalfUp(n, d) = (n * 2 + d) / (d * 2)        // enteros no negativos

POR_KG:
  peso_facturable = max(peso_gramos, minimo_gramos)
  bruto = roundHalfUp(precio_kg_centavos * peso_facturable, 1000)
  subtotal = max(bruto, minimo_centavos)

POR_TAMANO / POR_PIEZA / POR_PIEZA_GRANDE:
  subtotal = max(precio_variante_centavos * cantidad * multiplicador,
                 minimo_centavos)

SERVICIO CON TRAMOS (Planchado):
  unidades = suma(cantidad_i * unidades_tramo_i) de las líneas del servicio
  subtotal_servicio = tramo(unidades)
  tramo(q) = precio del tramo activo que contiene q, si q <= 12
           = (q div 12) * tramo(12) + tramo(q mod 12), si q > 12

  subtotal_linea_i = roundHalfUp(subtotal_servicio * unidades_i, unidades)
  (la última línea absorbe la diferencia de redondeo)
  comision_i = cantidad_i * precio_comision_variante_i    // lineal, sin descuento

PRECIO_VARIABLE:
  subtotal = max(monto_capturado, minimo_centavos)   // cantidad = 1
```

- `multiplicador` es 1 en Fase 1. En Planchado, `unidades_tramo` (1 Normal,
  2 Grande) es una propiedad de la variante y solo sirve para contar unidades
  del tramo; no multiplica el precio ni la comisión.
- En líneas `POR_KG`, `cantidad = 1` y manda `peso_gramos`; en líneas por
  pieza, `peso_gramos = 0` y manda `cantidad`. En `PRECIO_VARIABLE`,
  `cantidad = 1` y el monto va en `precio_unitario_centavos`.
- `subtotal_orden = suma(subtotal de líneas)`.
- `total = subtotal_orden − ahorro_promocion + domicilio` (el domicilio ya
  se cobra desde ADR-055; el ahorro llega con la promoción siguiente).
- **Promoción de miércoles (Fase 2, ADR-060)**: solo líneas del servicio
  `LAVADO` (con `permite_promocion` y fila `promocion` activa: $18.00/kg,
  día 3 —miércoles—, `requiere_pago_anticipado=1` desde V2), solo si la
  fecha del negocio es miércoles, el método es `EFECTIVO` o
  `TRANSFERENCIA` y el pago anticipado cubre el total **ya con** promo.
  Ahorro por línea:
  `(precioKg − precioPromoKg) × pesoFacturable / 1000` con `roundHalfUp`,
  guardado en `promocion_id`, `ahorro_promocion_centavos` y por línea en
  `orden_item.promocion_aplicada/ahorro_centavos`. Express nunca entra;
  sin pago total anticipado no hay promo y un pago posterior no la aplica
  retroactivamente.
- `iva_centavos = roundHalfUp(total * 16, 116)`; es informativo y **no** se
  suma al total.
- `orden_item.iva_centavos` se calcula por línea solo para el detalle del
  ticket; el IVA que se reporta es el de la orden y **no** se obtiene sumando
  las líneas (evita diferencias de redondeo).
- `saldo = total − anticipo` (Fase 2/ADR-061: el anticipo es la suma de la
  tabla inmutable `pago` de V10. En captura/edición la intención es método +
  recibido —sin campo de monto pagado y sin referencia—: en efectivo el
  aplicado es `min(recibido, resto)` y el cambio `recibido − aplicado`;
  en tarjeta/transferencia el aplicado es el resto del total. No hay pago
  mayor que el total: el excedente en efectivo vuelve como cambio. En
  edición los pagos previos se conservan y un total nuevo menor que lo
  pagado se rechaza; el detalle registra pagos posteriores sobre el saldo
  (en efectivo con recibido, en tarjeta/transferencia con monto a aplicar).
- Se rechaza cualquier línea con `subtotal <= 0`.

### 7.1.1 Validaciones obligatorias por línea

| Tipo | Validación |
|---|---|
| `POR_KG` | `peso_gramos > 0`. **Cero kilos se rechaza**, salvo el **secado marcado como pendiente** («por pesar en seco»): con la marca explícita el peso0 es una línea pendiente con subtotal 0, y cualquier otro `POR_KG` —incluido el secado sin la marca— sigue rechazado |
| `POR_TAMANO`, `POR_PIEZA`, `POR_PIEZA_GRANDE` | `cantidad > 0`; `peso_gramos = 0` |
| `PRECIO_VARIABLE` | `precio_unitario_centavos > 0`, `cantidad = 1`; exige autorización **solo si el servicio tiene `requiere_autorizacion`** —costura sí, tintorería no (ADR-055)— |
| Servicio con tramos (`PLANCHADO`) | `cantidad > 0`; `peso_gramos = 0`; debe existir un tramo activo que contenga las unidades totales de la orden |
| `DOMICILIO_KM`, `POR_ARTICULO` | **No seleccionables en Fase 1**; el dominio lanza `ReglaNegocioException` |

Los tramos deben ser contiguos desde 1, sin solapes ni huecos, con
`precio_total_centavos > 0`. **No se exige monotonía**: 10 = $120 y 11 = $135 es
válido. Si al guardar los tramos queda un hueco, se rechaza la edición completa.

Además: el servicio y la variante deben estar activos, la variante debe
pertenecer al servicio y no se aceptan precios negativos. El servidor ignora
cualquier precio o total que venga del navegador.

### 7.2 Ejemplos de aceptación

| Caso | Cálculo | Total |
|---|---|---:|
| Lavado 3.0 kg | mínimo 5 kg → 2000 × 5000 / 1000 | $100.00 |
| Lavado 6.2 kg | 2000 × 6200 / 1000 | $124.00 |
| Express 5.4 kg | 3000 × 5400 / 1000 | $162.00 |
| Secado 4.0 kg | mínimo $75 | $75.00 |
| Secado 4.999 kg | 1500 × 4999 / 1000 = 7498.5 → 7499; mínimo $75 | $75.00 |
| Secado 5.001 kg | 1500 × 5001 / 1000 = 7501.5 → **7502** | $75.02 |
| Secado 5.4 kg | 1500 × 5400 / 1000 = 8100 | $81.00 |
| Edredón kingsize | 12000 | $120.00 |
| 2 tenis | 10000 × 2 | $200.00 |
| Planchado 5 normales | tramo 5 | $75.00 |
| Planchado 6 normales | tramo 6 (media docena) | $70.00 |
| Planchado 11 normales | tramo 11 | $135.00 |
| Planchado 12 normales | tramo 12 (docena) | $120.00 |
| Planchado 13 normales | docena + tramo 1 = 12000 + 1500 | $135.00 |
| Planchado 10 piezas con 1 grande | 9 normales + 1 × 2 unidades = 11 | $135.00 |
| 5 normales + 1 especial | 7500 + 6000 | $135.00 |
| 10 piezas con 1 grande + 1 especial | 11 unidades + especial = 13500 + 6000 | $195.00 |
| Orden de $120.00 | IVA incluido 16% | $16.55 |
| Costura $150 | monto capturado | $150.00 |

El IVA del ejemplo de $120.00 es `roundHalfUp(12000×16, 116) = 1655`.

### 7.3 IVA y precios

Los precios ya incluyen IVA. No se agrega línea de impuesto, no se resta y no
se muestra un subtotal sin IVA. Solo se guarda `iva_centavos` para reportes.

---

## 8. Folio

- Formato `LAV-AAAA-000001`, secuencia anual.
- Se genera dentro de la transacción de creación:

```sql
INSERT INTO secuencia_folio (anio, ultimo_numero)
VALUES (:anio, 1)
ON CONFLICT(anio) DO UPDATE SET ultimo_numero = ultimo_numero + 1
RETURNING ultimo_numero;
```

- El año se toma de `LocalDate.now(ZONA_NEGOCIO)`.
- No se reutilizan folios cancelados.
- El `UNIQUE` de `orden.folio` es la garantía final.

---

## 9. Máquina de estados

```
RECIBIDA ──> EN_PROCESO ──> LISTA ──> ENTREGADA
    │             │            │
    └─────────────┴────────────┴──> CANCELADA
                  LISTA ──(reproceso, admin)──> EN_PROCESO
```

| Transición | Rol | Condición |
|---|---|---|
| RECIBIDA → EN_PROCESO | Operador, Admin | Sin líneas pendientes de autorización (el secado por pesar en seco **no** lo bloquea) |
| EN_PROCESO → LISTA | Operador, Admin | Todos los ítems terminados y **sin secado por pesar en seco** |
| LISTA → ENTREGADA | Operador, Admin | `saldo = 0`; con saldo > 0 la UI bloquea avisando el monto pendiente y sin transitar (ADR-061) |
| LISTA → EN_PROCESO | Admin | Reproceso; se conserva historial |
| RECIBIDA / EN_PROCESO / LISTA → CANCELADA | Admin | Motivo obligatorio; auditoría |
| ENTREGADA → * | Nadie | No se reabre; un reproceso genera orden nueva |

Reglas:

- Toda transición escribe `evento_auditoria` con estado anterior y nuevo.
- `CANCELADA` no borra la orden ni sus líneas.
- El operador puede **solicitar** cancelación, pero solo el administrador la
  ejecuta (en Fase 1 la solicitud es una nota y el aviso en pantalla; el flujo
  formal de aprobación llega con pagos).
- `ENTREGADA` se implementa con la guarda `saldo = 0`; el botón «Entregar»
  del detalle alerta con el monto pendiente si hay saldo y pide confirmación
  («Orden pagada. ¿Desea marcarla como entregada?») si no lo hay (ADR-061).
- **Estados por servicio (ADR-062)**: cada `orden_item` recorre
  `RECIBIDO → EN_PROCESO → COMPLETADO → ENTREGADO` (escaneo del folio en
  `/actualizar-estado`, auditoría `SERVICIO_ESTADO`); la orden se sincroniza
  (primer avance → `EN_PROCESO`; todos completados → `LISTA` fijando
  `completado_at`; todos entregados → `ENTREGADA` solo con saldo 0, con el
  cargo de almacenamiento ya persistido si aplica). Los atajos de un clic
  sincronizan los ítems en bloque auditando cada paso; si un atajo
  contradice el estado granular, manda el granular. Ítems de una orden
  `CANCELADA` no avanzan.

---

## 10. Costura con precio variable

1. El operador agrega la línea, captura el monto y una descripción. La línea
   queda con `autorizado_por = NULL`.
2. La orden se puede guardar en `RECIBIDA`, pero **no** avanza a `EN_PROCESO`
   mientras exista una línea de costura sin autorizar.
3. El administrador ve la cola "Precios por autorizar" —de órdenes en
   `RECIBIDA` o `EN_PROCESO`—, revisa el monto y autoriza o rechaza.
   Autorizar escribe `autorizado_por` y auditoría con monto anterior/nuevo.
4. Si rechaza, la orden vuelve al operador para corregir; no se borra la
   línea, se edita y se audita.
5. Una orden con costura nunca se marca `LISTA` con líneas pendientes.

---

## 11. Tickets

### 11.1 Copias

| Copia | Contenido |
|---|---|
| `CLIENTE` | Nombre del negocio, **su dirección y teléfono de contacto** y su lema (como la nota física; **sin dirección ni teléfono del cliente**), folio a doble ancho, fecha, cliente (solo nombre), líneas con precio, renglón «Servicio a domicilio» si hay cargo, renglón «Promoción miércoles» negativo si hay ahorro (Fase 2), `TOTAL`, `IVA incluido 16%` informativo, «Anticipo» y «Pendiente de Pagar»/«PAGADO» según el saldo (Fase 2/ADR-062), fecha de entrega y leyenda de almacenamiento verbatim (ADR-062)ías (ADR-055). **En Fase 1 no muestra ahorro, anticipo ni saldo** (valen 0) |
| `CONTROL` | Nombre y lema del negocio (sin dirección ni teléfono del negocio), datos completos del cliente (Nombre / Domicilio / Teléfono), detalle de líneas y domicilio, promoción/anticipo/saldo como en CLIENTE, folio resaltado, operadora, hora, estado, notas internas y detalle de planchado (piezas normal/grande/especial) |
| `CANASTA` | Sin encabezado del negocio: el folio resaltado es su primer elemento prominente, luego el nombre del cliente y los servicios **sin precios** (sin observaciones, sin fecha estimada ni casilla; ADR-055) |

El folio se imprime **grande y con etiqueta** («Folio: LAV-…») junto a su
código de barras **Code128** en las tres copias —en PDF como rectángulos
dentro del área imprimible (tamaño destacado legible en 80 mm, encogiendo
solo si excede el ancho), en ESC/POS con `GS k` y el folio legible debajo—.
En la vista previa F10 el folio es el placeholder «SIN GUARDAR»: se lee
«Folio: SIN GUARDAR» y su barcode es el de ese texto. La leyenda de
almacenamiento verbatim (ADR-062) va **solo en CLIENTE**; CONTROL muestra el
cargo ya persistido si lo hay y CANASTA no imprime la leyenda.

Ninguna copia muestra el desglose del cálculo de domicilio (km, litros,
gasolina): ese desglose vive solo en el snapshot interno `domicilio_detalle`
(ADR-055). El modo de entrega tampoco aparece: solo «Servicio a domicilio»
con su costo final, sea recoger y entregar o solo entrega (ADR-056).

El secado «por pesar en seco» se imprime como `Secado (por pesar en seco)`
con cantidad `Por pesar` e importe `Por pesar` en `CLIENTE` y `CONTROL`;
`CANASTA` lo imprime igual pero sin el importe, como todos sus precios
(ADR-056). Al capturar los kilos, la reimpresión muestra el kilaje y el
costo real.

### 11.2 Formato

- **80 mm, 48 caracteres** por línea (Font A, 12×24; 72 mm imprimibles),
  monoespaciado. El ancho y las columnas son configuración (`lava.print`), no
  constantes del código: las 32 columnas eran el supuesto de 58 mm y ya no
  aplican (ADR-050). Font B (64 columnas) existe pero no se usa por defecto.
- Ancho de las líneas de servicio: descripción hasta 29 caracteres, cantidad
  8 a la derecha, importe 9 a la derecha, separados por un espacio; las líneas
  sin cantidad dejan 38 para la descripción. La copia `CANASTA` imprime el
  folio a doble ancho y doble alto (24 columnas efectivas) para leerlo a
  distancia.
- Encabezado: `LIMPIO & LISO`, `Lavandería`, dirección `Calle Ejemplo #000`,
  teléfono `000 000 0000`, lema `"Nosotros lo hacemos por ti"` —en `CLIENTE`
  van siempre; `CONTROL` conserva nombre y lema sin dirección ni teléfono del
  negocio, y `CANASTA` no lleva encabezado del negocio.
- Importes alineados a la derecha; descripciones truncadas con `...` (tres
  puntos ASCII, no `…`) si exceden, porque CP850 y WinAnsi no representan el
  carácter U+2026.
- Charset **CP858** en ESC/POS (tabla 19, `CP858_Euro`): cubre ñ, acentos, ¿, ¡
  y €; CP850 queda como respaldo si el firmware no acepta la tabla 19. En PDF,
  fuente estándar Helvetica con `WinAnsiEncoding` (verificado: cubre ñ, á, é,
  í, ó, ú, ü, ¿, ¡ y €).
- Evitar en el ticket caracteres fuera de CP858: comillas curvas, guion largo,
  elipsis, viñetas y emoji. Se normaliza a NFC y se valida con
  `CharsetEncoder.canEncode`; lo no representable se sustituye por `?`.
- Sin códigos de barras, sin logo y sin CFDI.
- El ticket muestra `IVA incluido 16%: $X` como dato informativo.

### 11.3 Contrato

```java
public interface TicketPrinter {
    void print(TicketDoc doc, TicketCopy copy) throws TicketPrintException;
}
```

- `TicketDoc` es inmutable y contiene solo datos ya calculados (folio, líneas,
  totales, textos). `ticket` no consulta la base.
- Adaptadores: `PdfTicketPrinter`, `EscPosTicketPrinter`, `FakeTicketPrinter`.
- Selección por configuración:

```yaml
lava:
  print:
    mode: ${LAVA_PRINT_MODE:pdf}          # pdf | escpos | fake
    output-dir: ${LAVA_TICKET_OUTPUT_DIR:./tickets}
    paper-width-mm: ${LAVA_PAPER_WIDTH_MM:80}
    columns: ${LAVA_TICKET_COLUMNS:48}    # Font A a 80 mm; 64 = Font B
```

- `columns` gobierna el truncado y la alineación: el renderizador no debe
  asumir 32 ni 48 en el código. Con `48` (valor por defecto) la descripción
  admite 29 caracteres y el importe se alinea a la derecha; con `64` se
  recalcula el ancho disponible.
- PDF: un archivo por copia, `LAV-2026-000001-CLIENTE.pdf`, en `output-dir`;
  página de 80 mm de ancho y alto variable, con la misma retícula de 48
  columnas que la impresora, para que la vista previa coincida con el papel.
- El adaptador falso captura los documentos en memoria para pruebas.

### 11.4 Cola e idempotencia

- Al crear la orden —o al autorizar la última línea de costura pendiente— se
  insertan **tres** filas `PENDIENTE` en `ticket_impresion`, en la misma
  transacción, una por copia. Una orden con costura sin autorizar **no genera
  tickets**, para no imprimir un precio que todavía puede cambiar.
- Después del commit se procesan las pendientes.
- Reclamar trabajo (dos pasos, para no marcar como impreso algo que aún no
  salió):
  1. `UPDATE ticket_impresion SET estado='EN_PROCESO', claimado_at=?,
     intentos=intentos+1 WHERE id=? AND estado='PENDIENTE'`. Si no actualiza
     filas, otro proceso ya lo tomó.
  2. Imprimir. Si tiene éxito: `estado='IMPRESO', impreso_at=?`. Si falla:
     `estado='FALLIDO'`.
- Recuperación al arranque: toda fila `EN_PROCESO` con `claimado_at` más
  antiguo que 2 minutos se marca `FALLIDO` (el proceso murió a mitad de la
  impresión) y se ofrece reimpresión. No hay reintento automático infinito.
- Reimprimir crea una fila nueva con `reimpresion_de` y auditoría; nunca
  duplica la original.
- El índice parcial garantiza una sola copia original por orden y tipo.

---

## 12. Seguridad y sesión

- Formulario propio en `/login`; sin HTTP Basic.
- BCrypt fuerza 12; `username` sin distinguir mayúsculas.
- Sesión de **30 minutos** (`server.servlet.session.timeout: 30m`).
- Cookie `HttpOnly`, `SameSite=Lax`; sin `Secure` porque el tráfico es HTTP
  en loopback.
- CSRF activo en todos los POST; los formularios Thymeleaf incluyen el token.
  HTMX se usa para lecturas y fragmentos; las mutaciones van por formulario.
- Logout por POST.
- Sin "recordarme", sin recuperación por correo, sin OAuth.
- Autoridades: `ROLE_OPERADOR`, `ROLE_ADMINISTRADOR`, `ROLE_SOPORTE`.

| Ruta | Acceso |
|---|---|
| `/login`, `/setup`, `/css/**`, `/js/**`, `/vendor/**`, `/favicon.ico` | público |
| `/actuator/health` | público (solo loopback) |
| `/soporte/**` | Soporte, Administrador |
| `/catalogo/**`, `/usuarios/**`, `/auditoria/**`, `/negocio/**` | Administrador |
| `/autorizaciones/**` (incluye autorizar y rechazar costura) | **Administrador** |
| `POST /ordenes/{folio}/cancelar` | **Administrador** |
| `POST /ordenes/{folio}/reproceso` | **Administrador** |
| `/` (Panel) | **Operador, Administrador** (Soporte recibe 403; ADR-054) |
| `/**` | autenticado |

Matriz pantalla × rol (ADR-054). Es la fuente de verdad del menú: el enlace
«Panel» se oculta a Soporte y el logotipo lo lleva a `/soporte`.

| Pantalla | Operador | Administrador | Soporte |
|---|---|---|---|
| `/` Panel del día | ✅ | ✅ | — (403) |
| `/clientes`, `/clientes/{id}` | ✅ | ✅ | — (403) |
| `/ordenes/**` (lista, detalle, nueva, editar) | ✅ | ✅ | — (403) |
| `/catalogo` | — (403) | ✅ | — (403) |
| `/usuarios` | — (403) | ✅ | — (403) |
| `/autorizaciones` | — (403) | ✅ | — (403) |
| `/negocio` | — (403) | ✅ | — (403) |
| `/auditoria` | — (403) | ✅ | — (403) |
| `/soporte` | — (403) | ✅ | ✅ |

Tras iniciar sesión, Soporte aterriza en `/soporte`; Operador y Administrador
en `/` (o en la ruta que intentaron abrir). La pantalla de soporte no muestra
PII: versión, estado de la base y configuración de la impresora.

Reglas obligatorias:

- El `/` del Panel se autoriza **explícitamente** con
  `hasAnyRole("OPERADOR", "ADMINISTRADOR")` antes de `anyRequest()`: Soporte
  recibe 403 y nunca ve el Panel (ADR-054). El resto de matchers no cambia.
- La contraseña se valida contra el **rol destino**: mínimo 8 para
  Administrador y 5 para Operador y Soporte, distinta del username, con
  confirmación coincidente y sin reglas de símbolos (§6, ADR-054).
- La protección de `/autorizaciones/**` y de las acciones de cancelación y
  reproceso se declara **explícitamente** en `SecurityFilterChain`; no puede
  depender de la regla `/**`. Además, el servicio de órdenes vuelve a validar
  el rol del actor: defensa en profundidad, no solo filtro de URL.
- El operador puede abrir `/ordenes/{folio}` y solicitar cancelación con una
  nota, pero el `POST` de cancelación le responde **403**.
- El último administrador activo no se puede desactivar **ni cambiar de rol**;
  la comprobación se hace dentro de la transacción y responde **409**.
- Control de sesiones concurrentes: se configura
  `sessionManagement().maximumSessions(1).maxSessionsPreventsLogin(false)
  .expiredUrl("/login?expired")` y un bean `SessionRegistry` respaldado por
  `HttpSessionEventPublisher`. Resetear contraseña, desactivar un usuario o
  **cambiarle el rol** invalida sus sesiones de inmediato; no se espera el
  timeout de 30 minutos (ADR-043).
- Los errores de login no revelan si el usuario existe.

---

## 13. Auditoría

Eventos mínimos:

- `SETUP_ADMIN`, `LOGIN_OK`, `LOGIN_FALLO`, `LOGOUT`.
- `CLIENTE_CREADO`, `CLIENTE_EDITADO`, `CLIENTE_DESACTIVADO`.
- `SERVICIO_CREADO`, `SERVICIO_EDITADO`, `SERVICIO_DESACTIVADO`,
  `VARIANTE_CREADA`, `VARIANTE_EDITADA`, `PRECIO_CAMBIADO` (con antes/después).
- `ORDEN_CREADA`, `ORDEN_EDITADA`, `ORDEN_ESTADO`, `COSTURA_AUTORIZADA`,
  `COSTURA_RECHAZADA`, `SERVICIO_ESTADO`, `PAGO_REGISTRADO`,
  `ALMACENAMIENTO_CARGADO`, `ALMACENAMIENTO_CANCELADO`.
- `TICKET_IMPRESO`, `TICKET_FALLIDO`, `TICKET_REIMPRESO`.
- `USUARIO_CREADO`, `USUARIO_DESACTIVADO`, `USUARIO_ROL_CAMBIADO`,
  `PASSWORD_RESET`, `NEGOCIO_EDITADO` (con antes/después).

Cadena de hash:

```
payload    = entidad|entidad_id|accion|actor|ocurrido_at|antes|despues
hash_actual = SHA-256(hash_anterior + payload)     // hexadecimal
```

- `actor` es `actor_id` como texto; cuando es `NULL` (por ejemplo
  `LOGIN_FALLO` de un usuario inexistente) se usa la cadena vacía `""`. La
  misma regla se aplica al firmar y al verificar, para que la cadena no dé
  falsos positivos. `LOGIN_FALLO` usa **siempre** `actor_id` nulo (ADR-042):
  la cuenta intentada queda en `entidad_id` y en `despues`.
- `antes` y `despues` nulos se serializan como `null` literal; el JSON es
  canónico (claves ordenadas, sin espacios).

El primer evento usa `hash_anterior` = 64 ceros. `antes` y `despues` son JSON
canónico (claves ordenadas). La pantalla `/auditoria` permite filtrar y
**verificar la cadena**; si se rompe, se muestra una alerta y se registra el
hallazgo. La tabla no admite UPDATE ni DELETE (triggers).

El detalle de una orden incluye su **historial** (ADR-062): los eventos de
su entidad y de sus tickets en orden cronológico inverso, con fecha/hora
del negocio, actor visible y resumen antes→después en lenguaje llano (sin
hashes): debe permitir reconstruir qué línea, pago o cargo explica cada
cambio de importe.

---

## 14. Pantallas

| Ruta | Pantalla | Rol |
|---|---|---|
| `/setup` | Datos del negocio y alta del primer administrador (una sola vez) | público |
| `/login` | Acceso | público |
| `/` | Panel del día: órdenes de hoy, pendientes por estado, accesos rápidos | Operador, Admin |
| `/clientes` | Lista, búsqueda por nombre/teléfono, alta y edición | Operador, Admin |
| `/clientes/{id}` | Ficha, historial de órdenes | Operador, Admin |
| `/ordenes/nueva` | Captura: cliente (buscar o crear en línea), líneas, peso, cargas, vista previa del total | Operador, Admin |
| `/ordenes` | Búsqueda por folio, cliente, teléfono, estado y fecha | Operador, Admin |
| `/ordenes/{folio}` | Detalle, estados, tickets, reimpresión, cancelación | Operador, Admin |
| `/ordenes/{folio}/editar` | Modificar líneas en `RECIBIDA` o `EN_PROCESO`; el monto de una línea de precio variable solo lo cambia el Admin | Operador, Admin |
| `/ordenes/actualizar-estado` | Escaneo por folio: tarjeta de la orden con cada servicio y avance granular (ADR-062) | Operador, Admin |
| `/autorizaciones` | Cola de costura por autorizar | Admin |
| `/catalogo` | Servicios, variantes y precios: alta, edición, activación y desactivación; promoción | Admin |
| `/usuarios` | Alta, baja, rol y reset de contraseña | Admin |
| `/negocio` | Datos del negocio: nombre, dirección, teléfono y lema | Admin |
| `/auditoria` | Consulta y verificación de cadena | Admin |
| `/soporte` | Versión, estado de la base y de la impresora; sin PII | Soporte, Admin |

Lineamientos de UI:

- Todo en español, `lang="es-MX"`, teclado primero, foco visible.
- Formularios con etiquetas, mensajes de error junto al campo y resumen arriba.
- Nada de CDN: CSS, HTMX y fuentes servidos localmente.
- Importes con `$1,234.56`; pesos con `6.2 kg`; fechas `dd/mm/aaaa`.
- Confirmación explícita antes de cancelar o desactivar.

### 14.1 Dependencias de frontend y librerías (vendorizadas)

Versiones verificadas el 2026-12-08; se fijan y se documentan en el layout.

| Dependencia | Versión | Licencia | Uso |
|---|---|---|---|
| HTMX | **2.0.11** | 0BSD | Interacciones de servidor; `src/main/resources/static/vendor/htmx-2.0.11.min.js` (52.182 B) |
| PDFBox | **3.0.7** | Apache-2.0 | `PdfTicketPrinter`; Helvetica + `WinAnsiEncoding` |
| escpos-coffee | **4.1.0** | MIT | `EscPosTicketPrinter`; `CP858_Euro` |

- HTMX se sirve desde `static/vendor/` con su archivo `LICENSE-htmx-0BSD.txt`;
  se referencia con `defer` y un comentario con versión, URL de origen y SRI.
- Endurecimiento para CSP `default-src 'self'`: `htmx.config.allowEval=false`,
  `allowScriptTags=false`, `includeIndicatorStyles=false`; no se usa `hx-on:*`
  ni `js:`.
- PDF: Helvetica basta para el español; solo si se exige render idéntico entre
  máquinas se embebe DejaVu Sans 2.37 (licencia Bitstream Vera/Arev).
- `escpos-coffee`: llamar a `setCharacterCodeTable(CP858_Euro)` **después** de
  `initializePrinter()`, porque `ESC @` puede reiniciar la tabla.

### 14.2 Decisiones de UI para Fase 1

Resuelven las ambigüedades de `docs/UX-FASE-1.md` §12:

| Tema | Decisión |
|---|---|
| Anticipo, saldo y promoción | **Fase 2 (ADR-060/061)**: la captura trae sección «Pago» por método y monto recibido (sin campo de monto pagado ni de referencia); el detalle muestra Anticipo/Saldo e insignia derivada Pagada/Pendiente ($saldo) solo cuando hay pago registrado. En Fase 1 no se mostraban |
| Botón `ENTREGADA` | **«Entregar» en LISTA (ADR-061)**: con saldo bloquea avisando el monto pendiente y ofreciendo «Registrar pago» en la misma pantalla; pagada pide confirmación y transita auditada |
| Orden con costura sin autorizar | Se guarda en `RECIBIDA`, se puede editar, pero **no** avanza a `EN_PROCESO` ni genera tickets. La UI avisa: "Costura pendiente de autorización; los tickets se imprimen al autorizar" |
| Desactivar o cambiar rol del último administrador | La acción se bloquea en la UI y el servidor responde **409**; se muestra el motivo |
| Captura de orden | **Una sola página** con cliente, líneas, peso, cargas y total visibles; no asistente multipaso |
| Identificador visible | Solo el folio `LAV-AAAA-000001`; nunca el id interno |
| Modificar en proceso | La orden en `EN_PROCESO` se modifica con el mismo formulario que en `RECIBIDA` —mismo botón «Modificar orden» en el detalle—; `LISTA` y `CANCELADA` no se editan y su GET manda al detalle con el aviso (ADR-056) |
| Monto de línea variable | Cambiar el monto de costura o tintorería **solo lo hace el Administrador**: el operador recibe 403 con el motivo; la línea se empareja con la previa por servicio, variante y monto (prefiriendo la misma posición, nunca por descripción) y una línea variable nueva en `EN_PROCESO` también exige Administrador; una costura cuyo monto cambie vuelve a la cola de autorización (ADR-056) |
| Secado sin báscula | El panel de Secado trae la casilla «Aún no lo peso»: la línea entra como `Secado (por pesar en seco)` con «Por pesar» en Cant. e Importe y **no suma al total**; no bloquea `EN_PROCESO` ni las tickets, pero **sí bloquea `LISTA`** hasta capturar los kilos (ADR-056) |
| Modo de entrega | El panel de domicilio trae «¿Qué se hará?» con *Recoger y entregar* (factor 4) y *Solo entrega* (factor 2); el costo se recalcula al cambiar de modo y el snapshot guarda modo y factor (ADR-056) |
| Orden modificada tras imprimir | El detalle avisa «La orden cambió después de imprimir. Reimprima los tickets.» mientras la última impresión sea anterior al último cambio de la orden (ADR-056) |
| Fecha de entrega por defecto | Al abrir **Nueva orden** (no en edición) el campo se precarga desde el servidor: mañana (domingo → lunes); miércoles ≥15:00 → viernes; con más de 7 órdenes vivas de lavado creadas hoy (`RECIBIDA`/`EN_PROCESO` con línea `LAVADO`/`EXPRESS`) → hoy+2 saltando domingo —ambas reglas de +2 no se suman— (ADR-061). Las casillas L–S siguen permitiendo otro día |
| Actualizar estado | `/ordenes/actualizar-estado` (Operador/Admin): campo «Escanee o escriba el folio» con autofocus (el escáner actúa como teclado); la tarjeta muestra folio grande, cliente, estado de pago y cada servicio con su estado y botón «Avanzar a …» (POST CSRF por ítem) más «Avanzar todos». Sin JS el form envía por POST y repinta la tarjeta (ADR-062) |
| Pago siempre visible | Lista, detalle, Panel y tarjeta de escaneo muestran **Pagada** (saldo 0 habiendo pago) o **Pendiente de Pagar ($saldo)** (saldo > 0, incluido sin anticipo); sin pago no hay insignia con montos sueltos (ADR-062) |
| Almacenamiento | $2.00/día natural tras 15 días desde `completado_at`: se muestra calculado en lista/detalle, se persiste al intentar entregar (suma al saldo y bloquea hasta pagarlo) y solo el Administrador puede cancelarlo (auditoría); la leyenda verbatim va solo en el ticket CLIENTE (ADR-062) |
| Entrega hoy | **Solo con lavado express**: si la fecha de entrega es hoy (zona del negocio) y ninguna línea final es `EXPRESS`, crear o editar responde **422** con «La entrega hoy solo aplica si la orden incluye lavado express. Elija otro día de entrega.» —sin consumir folio ni persistir cambios—. Las casillas del día calculan la ocurrencia desde **hoy**, que el servidor renderiza en `data-hoy`; si cae en hoy y la nota no tiene express, la casilla salta a la próxima semana (+7 días). Sin JS manda el input de fecha y la validación del servidor (ADR-057) |

---

## 15. Configuración nueva

```yaml
server:
  servlet:
    session:
      timeout: 30m
      cookie:
        http-only: true
        same-site: lax

lava:
  business:
    # Solo la zona horaria es configuración. Nombre, dirección, teléfono y
    # lema se capturan en /setup y viven en la tabla `negocio` (ADR-045).
    timezone: America/Mexico_City
  print:
    mode: ${LAVA_PRINT_MODE:pdf}
    output-dir: ${LAVA_TICKET_OUTPUT_DIR:./tickets}
```

El repositorio **no contiene datos reales** del negocio ni de personas. La
instalación arranca sin fila `negocio` y sin usuarios; todo se captura en
`/setup`.

`LAVA_PRINT_MODE=fake` en pruebas; `pdf` en desarrollo; `escpos` en producción
cuando la impresora esté validada.

---

## 16. Pruebas y criterios de aceptación

### 16.1 Unitarias (dominio, sin Spring)

- Mínimo de 5 kg: 3.0 kg → $100.00; 4.999 kg → $100.00; 5.0 kg → $100.00.
- Lavado 6.2 kg → $124.00; express 5.4 kg → $162.00.
- Secado 4.0 kg → $75.00; 5.4 kg → $81.00; 0 kg rechazado.
- Tamaños: edredón, edrecolcha y cobertor en sus tres variantes.
- Piezas: tenis, chamarra, almohada chica/grande, tapete, mochila.
- Planchado por tramos: 1 → $15, 5 → $75, 6 → $70 (límite de media
  docena), 11 → $135, 12 → $120 (límite de docena), 13 → $135, 24 → $240,
  25 → $255; el tramo se busca por unidades de la orden y 10/11 no son monótonos.
- Planchado con Grande: 1 grande = 2 unidades ($30); 9 normales + 1 grande = 11
  unidades ($135).
- Planchado especial: $60 y comisión $30 por pieza; no cuenta para el tramo (5
  normales + 1 especial = $135).
- Comisión lineal por unidad ($5): no se reduce por el descuento del tramo.
- Tramos: contiguos, sin huecos ni solapes; un hueco se rechaza; no se exige
  monotonía.
- Redondeo mitad hacia arriba en `roundHalfUp` (0.5, 1.5, 2.5).
- **Medio centavo en línea `POR_KG`**: secado 5001 g → 7502 centavos; 4999 g y
  5000 g → 7500 centavos (mínimo $75).
- **Cero kilos rechazado** en `POR_KG` (lavado, express y secado), salvo el
  secado marcado «Aún no lo peso»: con la marca entra con subtotal 0 y espera
  la báscula (ADR-056); cualquier otro `POR_KG` sigue rechazado.
- IVA incluido: `roundHalfUp(total×16, 116)`; no se suma.
- Costura: monto variable, pendiente de autorización, bloqueo de estado.
- `DOMICILIO_KM` y `POR_ARTICULO` rechazados como no seleccionables en Fase 1.
- Catálogo: un servicio sin variante con precio no es vendible; `PRECIO_VARIABLE`
  sí lo es sin variantes; activar un borrador sin precio falla con 422.
- Teléfono de cliente: opcional y, si viene, **exactamente 10 dígitos** sin
  espacios ni símbolos (9, 11, letras o guiones se rechazan sin persistir;
  ADR-058), duplicado detectado al crear **y al editar** solo cuando hay
  teléfono, y búsqueda literal (un `%` o `_` no devuelve clientes).
- Folio: formato, año, secuencia y no reutilización; con `Reloj` inyectado,
  31-dic 23:59 y 1-ene 00:01 en `America/Mexico_City`.
- Máquina de estados: todas las transiciones válidas e inválidas por rol.
- Hash de auditoría: cadena válida, `actor` nulo (`LOGIN_FALLO`) y detección de
  alteración.

### 16.2 Integración (SQLite real en archivo temporal)

- Flyway aplica `V1` a `V7` desde cero, incluida la migración Java que
  recalcula `nombre_normalizado` (ADR-048).
- `V7` carga los 12 tramos de Planchado, `unidades_tramo` (Normal = 1, Grande =
  2), desactiva `Extra-grande` y crea `PLANCHADO_ESPECIAL` ($60 / $30).
- Alta de cliente y orden; totales persistidos coinciden con el dominio.
- `V4` deja `DOMICILIO` inactivo y el catálogo inicial solo expone servicios con
  precio.
- Servicio creado por el administrador con su variante y precio queda vendible;
  desactivarlo lo saca de la captura sin tocar órdenes históricas.
- Reparación de nombres: una fila con `nombre_normalizado = lower(nombre)` queda
  con el nombre sin acentos, se encuentra buscando sin acentos y una segunda
  pasada no cambia nada.
- Folio único con dos creaciones consecutivas; `UNIQUE` ante duplicado.
- Rollback: si falla la inserción de un ítem, no queda orden huérfana.
- `evento_auditoria` rechaza UPDATE y DELETE.
- `ticket_impresion`: tres filas originales; reimpresión crea una nueva.
- Búsqueda por folio, nombre y teléfono normalizado.

### 16.3 Web y seguridad (MockMvc)

- `/setup` funciona con 0 usuarios y da 404 con usuarios; crea negocio y
  administrador de forma atómica, y un teléfono inválido no crea nada.
- `/negocio`: operador → 403, administrador → 200; el cambio deja
  `NEGOCIO_EDITADO` con antes/después.
- Login correcto/incorrecto; no filtra existencia de usuario.
- Matriz de roles: operador no entra a catálogo, usuarios ni auditoría.
- Operador y administrador crean y editan clientes; desactivar es solo del
  administrador (403 para el operador). Crear el cliente desde la captura de la
  orden lo deja seleccionado y deja `CLIENTE_CREADO`. Editar hacia un teléfono ya
  usado pide confirmación salvo que sea el mismo cliente.
- Catálogo: operador → 403 en `/catalogo`; administrador crea servicio, variante
  y precio, y el cambio de precio deja `PRECIO_CAMBIADO` con antes/después.
- Tramos de Planchado: solo el administrador los edita (operador → 403); guardar
  un hueco o un solape repinta con error y no cambia nada.
- Id inexistente → 404 en `/catalogo/{id}`, `/catalogo/variantes/{id}` y
  `/clientes/{id}`; POST sin CSRF → 403 en **cada** ruta de mutación.
- Soporte no ve clientes, órdenes ni precios.
- POST sin CSRF → 403.
- Sesión configurada a 30 minutos.
- Último administrador no se puede desactivar **ni cambiar de rol** → 409.
- **`/autorizaciones` y autorizar/rechazar costura: operador → 403.**
- **Cancelar y reproceso: operador → 403; administrador → 200.**
- Resetear contraseña invalida la sesión activa del usuario (expiración
  inmediata, no al vencer los 30 minutos).
- Cambiar el rol invalida la sesión activa del afectado (ADR-043), y un cambio
  al mismo rol no genera evento de auditoría.
- **CSRF rancio (ADR-059):** un POST con el token de otra sesión —lo que
  pasa tras reiniciar el servidor— responde **302** a `/login?csrf` (POST al
  propio login) o `/login?expired` (demás POST) cuando el `Accept` es de
  navegador, con el aviso «Su sesión caducó. Vuelva a iniciar sesión.»; sin
  ese `Accept` conserva **403**. Nunca JSON ni `status`999, el token sigue
  rechazándose y la acción no se ejecuta.
- **Páginas de error amigables (ADR-059):** ruta inexistente → **404** con
  «Página no encontrada» en la vista `error`; sin permiso → «No tiene permiso
  para ver esta pantalla»; excepción no capturada → aviso genérico. Las
  páginas de error de Boot (403/404/500/excepción) apuntan a
  `/error/amigable`; los endpoints de `/actuator` conservan su JSON.

### 16.4 Impresión

- El adaptador falso recibe exactamente tres documentos por orden.
- PDF: se generan tres archivos con el folio y la copia en el nombre.
- Golden de texto: 48 columnas, acentos y ñ correctos; una descripción que
  excede el ancho se trunca con `...` sin desalinear el importe.
- Fallo de impresora → `FALLIDO`, sin duplicar; reimpresión auditada.
- Fila `EN_PROCESO` huérfana (proceso muerto) se recupera como `FALLIDO` al
  arrancar y ofrece reimpresión; nunca queda marcada como impresa sin papel.

### 16.5 Criterios de aceptación de la fase

1. Se crea una orden de lavado de 6.2 kg y el total es $124.00.
2. Una orden de 3 kg cobra el mínimo de 5 kg ($100.00).
3. Una orden de secado de 4 kg cobra $75.00.
4. Se imprimen las tres copias (PDF en desarrollo) y se reimprime sin duplicar.
5. Se consulta la orden por folio, cliente y teléfono.
6. La orden recorre `RECIBIDA → EN_PROCESO → LISTA` con auditoría.
7. El operador no puede cancelar ni reprocesar; el administrador sí, con motivo
   y auditoría.
8. El catálogo y los precios solo los cambia el administrador y queda el
   antes/después auditado.
9. La costura no avanza ni genera tickets sin autorización del administrador, y
   el operador recibe 403 en `/autorizaciones`.
10. Una orden de secado con 0 kg se rechaza con error explícito.
11. Secado de 5.001 kg cobra $75.02 (medio centavo redondeado hacia arriba).
12. Una fila `EN_PROCESO` huérfana se recupera como `FALLIDO` al arrancar y no
    queda marcada como impresa.
13. Resetear la contraseña de un usuario activo cierra su sesión de inmediato.
14. El catálogo inicial no ofrece ningún servicio sin precio y el administrador
    agrega uno nuevo (por ejemplo, un artículo de tintorería como `POR_PIEZA`)
    desde `/catalogo` y queda vendible sin recompilar.
15. Desde `/ordenes/nueva`, una operadora busca un cliente inexistente, lo crea
    en línea y la orden queda con ese cliente seleccionado.
16. `.\gradlew.bat check` verde, cobertura ≥ 80% global y ≥ 90% en cálculo de
    dinero, y revisión independiente del Reviewer.

---

## 17. Orden de implementación sugerido

1. `shared`: `Dinero`, `Peso`, `Reloj`, `ZonaNegocio`, errores.
2. `V1` a `V7` + pruebas de migración.
3. `identity`: setup, login, usuarios, roles, sesión.
4. `audit`: registro y cadena de hash.
5. `catalog`: repositorio, regla de venta, pantalla de administrador.
6. `customer`: repositorio, búsqueda, pantallas y alta en línea.
7. `order`: calculadora, folio, estados, repositorio, pantallas.
8. `ticket`: contrato, PDF, falso, cola, reimpresión.
9. Pruebas de seguridad y matriz de roles.
10. Revisión del Reviewer y correcciones.

Cada paso debe dejar `check` verde. No se acumulan pasos sin pruebas.

---

## 18. Riesgos

| Riesgo | Mitigación |
|---|---|
| Impresora física sin validar | Adaptador PDF/falso; el real se prueba cuando el dueño defina el modelo |
| HTMX vendorizado con versión incorrecta | Fijar una versión estable, guardarla en `static/vendor` y documentarla; sin CDN |
| Costura bloquea órdenes por autorización | Cola visible en el panel del administrador y aviso al operador |
| Zona horaria del sistema distinta | `ZoneId` fijo; pruebas con fechas cercanas a medianoche |
| SQLite un solo escritor | Pool de 1 conexión; transacciones cortas; sin reportes pesados en F1 |
| Cambios de precio afectan órdenes viejas | Snapshot en `orden_item`; probado |
| Auditoría se vuelve cuello de botella | Inserción append-only; índice por entidad y fecha |

---

## 19. Decisiones registradas

- **ADR-035:** primer administrador por `/setup` de un solo uso, sin
  credenciales por defecto.
- **ADR-036:** una migración por fase; `V1` solo tablas de Fase 1 y `V2` datos
  iniciales.
- **ADR-037:** fechas-hora en epoch UTC y fechas de negocio en
  `America/Mexico_City`.
- **ADR-038:** IVA incluido informativo; nunca se suma al total.
- **ADR-039:** mínimos (`minimo_gramos`, `minimo_centavos`) como datos del
  catálogo, no como constantes de código.
- **ADR-040:** cola de tickets con estado `EN_PROCESO` + `claimado_at` y
  recuperación al arranque; nunca se marca `IMPRESO` antes de imprimir.
- **ADR-041:** `/autorizaciones/**`, cancelar y reproceso se autorizan
  explícitamente por rol en el filtro y se revalidan en el servicio.
