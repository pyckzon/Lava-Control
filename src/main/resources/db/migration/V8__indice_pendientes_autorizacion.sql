-- V8: índice parcial para la cola de autorizaciones (spec §10, subcorte 3B).
--
-- La cola busca las líneas pendientes de costura: `autorizado_por IS NULL`
-- sobre `orden_item`. El índice parcial cubre solo esas filas —que siempre
-- son poquitas— así la consulta es pequeña y no paga por las miles de líneas
-- ya firmadas de las órdenes históricas. SQLite soporta índices parciales
-- desde 3.8.0.

CREATE INDEX ix_item_autorizado_pendiente ON orden_item(autorizado_por)
    WHERE autorizado_por IS NULL;
