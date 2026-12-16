-- V11: estados por servicio escaneables y almacenamiento (ADR-062).
-- orden_item.estado arranca en RECIBIDO y se recorre por escaneo
-- (RECIBIDO -> EN_PROCESO -> COMPLETADO -> ENTREGADO); el backfill sale del
-- estado de su orden. En orden: completado_at (se fija al entrar a LISTA o
-- al completarse el último ítem) y el cargo de almacenamiento $2.00/día.

ALTER TABLE orden_item ADD COLUMN estado TEXT NOT NULL DEFAULT 'RECIBIDO'
    CHECK (estado IN ('RECIBIDO','EN_PROCESO','COMPLETADO','ENTREGADO'));

UPDATE orden_item SET estado = 'EN_PROCESO'
  WHERE orden_id IN (SELECT id FROM orden WHERE estado = 'EN_PROCESO');
UPDATE orden_item SET estado = 'COMPLETADO'
  WHERE orden_id IN (SELECT id FROM orden WHERE estado = 'LISTA');
UPDATE orden_item SET estado = 'ENTREGADO'
  WHERE orden_id IN (SELECT id FROM orden WHERE estado = 'ENTREGADA');

ALTER TABLE orden ADD COLUMN completado_at INTEGER;
ALTER TABLE orden ADD COLUMN almacenamiento_centavos INTEGER NOT NULL DEFAULT 0
    CHECK (almacenamiento_centavos >= 0);
ALTER TABLE orden ADD COLUMN almacenamiento_dias INTEGER NOT NULL DEFAULT 0
    CHECK (almacenamiento_dias >= 0);
ALTER TABLE orden ADD COLUMN almacenamiento_cancelado INTEGER NOT NULL DEFAULT 0
    CHECK (almacenamiento_cancelado IN (0,1));

UPDATE orden SET completado_at = actualizado_at
  WHERE estado IN ('LISTA','ENTREGADA');
