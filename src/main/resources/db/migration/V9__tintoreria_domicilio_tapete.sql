-- V9: captura v2 — domicilio adelantado, tintorería variable y Tapete $70
-- (ADR-055; decisiones cerradas del dueño).
--
-- 1) Tapete único: $70.00 (antes $60.00).
-- 2) Tintorería: servicio genérico de precio variable SIN bloqueo de
--    autorización (requiere_autorizacion = 0): el operador captura concepto
--    y costo, y el administrador corrige después en la edición mientras la
--    orden siga en RECIBIDA. Costura mantiene su bloqueo (= 1).
-- 3) Domicilio: V4 lo dejó inactivo porque su calculadora no existía; con la
--    calculadora de km (ADR-055) se reactiva. Si la fila falta —instalación
--    rara— se inserta; si ya existe, solo se activa. Idempotente.

-- 1) Tapete: precio único del chico.
UPDATE servicio_variante
   SET precio_centavos = 7000
 WHERE servicio_id = (SELECT id FROM servicio WHERE codigo = 'TAPETE')
   AND nombre = 'Único';

-- 3a) Domicilio: reactivar la fila existente (V2 la creó, V4 la bajó).
UPDATE servicio
   SET activo = 1
 WHERE codigo = 'DOMICILIO' AND activo = 0;

-- 3b) Domicilio: insertar solo si no existe, con orden que no colisiona.
INSERT INTO servicio (codigo, nombre, tipo_calculo, minimo_gramos, minimo_centavos,
                      requiere_autorizacion, permite_promocion, activo, orden)
SELECT 'DOMICILIO', 'Servicio a domicilio', 'DOMICILIO_KM', 0, 3000, 0, 0, 1,
       COALESCE((SELECT MAX(orden) FROM servicio), 0) + 1
 WHERE NOT EXISTS (SELECT 1 FROM servicio WHERE codigo = 'DOMICILIO');

-- 2) Tintorería: después del último orden sin colisionar (tras COSTURA y
--    DOMICILIO), PRECIO_VARIABLE sin autorización.
INSERT INTO servicio (codigo, nombre, tipo_calculo, minimo_gramos, minimo_centavos,
                      requiere_autorizacion, permite_promocion, activo, orden)
SELECT 'TINTORERIA', 'Tintorería', 'PRECIO_VARIABLE', 0, 0, 0, 0, 1,
       COALESCE((SELECT MAX(orden) FROM servicio), 0) + 1
 WHERE NOT EXISTS (SELECT 1 FROM servicio WHERE codigo = 'TINTORERIA');
