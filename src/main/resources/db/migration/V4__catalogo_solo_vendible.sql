-- V4: el catálogo solo ofrece lo que se puede cobrar (ADR-046, spec §5.4).
--
-- Servicio a domicilio (`DOMICILIO`, tipo `DOMICILIO_KM`): el esquema ya lo
-- contempla, pero su calculadora por kilómetros todavía no existe, así que
-- queda inactivo para que no aparezca en la captura de la orden. Cuando exista
-- la calculadora de domicilio se reactiva con una migración nueva:
--
--     UPDATE servicio SET activo = 1 WHERE codigo = 'DOMICILIO';
--
-- `POR_ARTICULO` no se carga ni se activa nunca: la tintorería se modela como
-- servicios `POR_PIEZA` con su variante `Único` (ADR-046).

UPDATE servicio SET activo = 0 WHERE codigo = 'DOMICILIO';
