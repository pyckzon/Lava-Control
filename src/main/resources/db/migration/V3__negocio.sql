-- V3: identidad del negocio capturada en /setup (ADR-045).
-- Hasta esta fase la identidad vivía en application.yaml, lo que impedía
-- publicar el repositorio sin exponer dirección, teléfono y nombres reales.
-- La fila la inserta /setup: sin fila inicial, sin valores por defecto aquí.
-- La zona horaria sigue en lava.business.timezone (configuración, no dato).

CREATE TABLE negocio (
    id             INTEGER PRIMARY KEY CHECK (id = 1),
    nombre         TEXT    NOT NULL,
    direccion      TEXT    NOT NULL,
    telefono       TEXT    NOT NULL,
    lema           TEXT,
    actualizado_at INTEGER NOT NULL
);
