-- V1: esquema completo de la Fase 1 (docs/FASE-1-ESPECIFICACION.md §4).
-- Copia exacta del DDL aprobado; cualquier cambio requiere una migración nueva.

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
    activo                    INTEGER NOT NULL DEFAULT 1 CHECK (activo IN (0,1)),
    UNIQUE (servicio_id, nombre)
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
