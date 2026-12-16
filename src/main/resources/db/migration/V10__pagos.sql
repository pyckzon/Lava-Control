-- V10: pagos de la orden (Fase 2, primer corte) — tabla inmutable.
-- Los pagos nunca se editan ni se borran desde la app: solo se insertan.
-- pago_recibido_centavos/cambio_centavos solo aplican en EFECTIVO.
-- La promoción de miércoles ya existe desde V2 (LAVADO, 1800¢/kg, día 3,
-- requiere pago anticipado); esta migración no la siembra ni la altera.

CREATE TABLE pago (
    id                      INTEGER PRIMARY KEY AUTOINCREMENT,
    orden_id                INTEGER NOT NULL REFERENCES orden(id),
    monto_centavos          INTEGER NOT NULL CHECK (monto_centavos > 0),
    metodo                  TEXT    NOT NULL CHECK (metodo IN (
                                'EFECTIVO','TARJETA','TRANSFERENCIA')),
    referencia              TEXT,
    recibido_centavos       INTEGER CHECK (recibido_centavos IS NULL
                                OR recibido_centavos >= 0),
    cambio_centavos         INTEGER CHECK (cambio_centavos IS NULL
                                OR cambio_centavos >= 0),
    creado_por              INTEGER NOT NULL REFERENCES usuario(id),
    creado_at               INTEGER NOT NULL
);
CREATE INDEX ix_pago_orden ON pago(orden_id);
