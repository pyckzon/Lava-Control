-- V7: planchado por tramos (ADR-049, spec §5.6).
--
-- Planchado deja de cobrarse por pieza suelta: el precio sale de una tabla de
-- tramos por cantidad de unidades de la orden (1 a 12). Las variantes Normal y
-- Grande solo quedan para contar unidades (`unidades_tramo`) y pagar la
-- comisión lineal; su precio propio pasa a 0. La variante Extra-grande se
-- desactiva (nada se borra, ADR-046): esa pieza pasa al servicio aparte
-- PLANCHADO_ESPECIAL, que no cuenta para el tramo.
--
-- `ALTER TABLE ... ADD COLUMN ... NOT NULL DEFAULT ... CHECK (...)` cabe en una
-- sola sentencia porque el valor por omisión es constante: SQLite lo aplica a
-- las filas existentes sin reescribir la tabla.

ALTER TABLE servicio_variante ADD COLUMN unidades_tramo INTEGER NOT NULL DEFAULT 1 CHECK (unidades_tramo > 0);

UPDATE servicio_variante
   SET precio_centavos = 0, unidades_tramo = 1
 WHERE servicio_id = (SELECT id FROM servicio WHERE codigo = 'PLANCHADO')
   AND nombre = 'Normal';

UPDATE servicio_variante
   SET precio_centavos = 0, unidades_tramo = 2
 WHERE servicio_id = (SELECT id FROM servicio WHERE codigo = 'PLANCHADO')
   AND nombre = 'Grande';

UPDATE servicio_variante
   SET activo = 0
 WHERE servicio_id = (SELECT id FROM servicio WHERE codigo = 'PLANCHADO')
   AND nombre = 'Extra-grande';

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

-- La tabla exacta de la spec §5.6. No es monótona a propósito: 10 cuestan
-- $120, 11 cuestan $135 y la docena (12) vuelve a $120. El validador exige
-- tramos contiguos del 1 al 12, sin huecos ni solapes, pero no que crezcan.
WITH tramos (desde, precio) AS (
    VALUES (1, 1500),  (2, 3000),  (3, 4500),  (4, 6000),
           (5, 7500),  (6, 7000),  (7, 8500),  (8, 10000),
           (9, 11500), (10, 12000), (11, 13500), (12, 12000)
)
INSERT INTO servicio_tramo (servicio_id, desde, hasta, precio_total_centavos, activo, orden)
SELECT (SELECT id FROM servicio WHERE codigo = 'PLANCHADO'), desde, desde, precio, 1, desde
FROM tramos;

-- Planchado especial: la pieza difícil se cobra aparte ($60 al cliente, $30 de
-- comisión por pieza) y no entra al descuento por cantidad (spec §5.6).
INSERT INTO servicio (codigo, nombre, tipo_calculo, minimo_gramos, minimo_centavos,
                      requiere_autorizacion, permite_promocion, activo, orden)
VALUES ('PLANCHADO_ESPECIAL', 'Planchado especial', 'POR_PIEZA', 0, 0, 0, 0, 1, 15);

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos,
                               precio_comision_centavos, es_grande, es_extra_grande, activo)
SELECT id, 'Único', 6000, 3000, 0, 0, 1
FROM servicio WHERE codigo = 'PLANCHADO_ESPECIAL';
