-- V2: catálogo inicial de la Fase 1 (docs/FASE-1-ESPECIFICACION.md §5).
-- Precios de docs/LISTA-DE-PRECIOS.md; solo el administrador puede cambiarlos.
-- Variantes y promoción se insertan con SELECT sobre servicio.codigo para no
-- depender de ids autogenerados.

-- 5.1 Servicios (14)
INSERT INTO servicio (codigo, nombre, tipo_calculo, minimo_gramos, minimo_centavos,
                      requiere_autorizacion, permite_promocion, activo, orden)
VALUES
    ('LAVADO',     'Lavado de ropa',      'POR_KG',            5000, 0,    0, 1, 1, 1),
    ('EXPRESS',    'Lavado express',      'POR_KG',            5000, 0,    0, 0, 1, 2),
    ('SECADO',     'Secado',              'POR_KG',               0, 7500, 0, 0, 1, 3),
    ('EDREDON',    'Edredón',             'POR_TAMANO',           0, 0,    0, 0, 1, 4),
    ('EDRECOLCHA', 'Edrecolcha',          'POR_TAMANO',           0, 0,    0, 0, 1, 5),
    ('COBERTOR',   'Cobertor',            'POR_TAMANO',           0, 0,    0, 0, 1, 6),
    ('TENIS',      'Tenis',               'POR_PIEZA',            0, 0,    0, 0, 1, 7),
    ('CHAMARRA',   'Chamarra',            'POR_PIEZA',            0, 0,    0, 0, 1, 8),
    ('ALMOHADA',   'Almohada',            'POR_PIEZA',            0, 0,    0, 0, 1, 9),
    ('TAPETE',     'Tapete pequeño',      'POR_PIEZA',            0, 0,    0, 0, 1, 10),
    ('MOCHILA',    'Mochila',             'POR_PIEZA',            0, 0,    0, 0, 1, 11),
    ('PLANCHADO',  'Planchado',           'POR_PIEZA_GRANDE',     0, 0,    0, 0, 1, 12),
    ('COSTURA',    'Costura',             'PRECIO_VARIABLE',      0, 0,    1, 0, 1, 13),
    ('DOMICILIO',  'Servicio a domicilio','DOMICILIO_KM',         0, 3000, 0, 0, 1, 14);

-- 5.2 Variantes y precios (21)
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Normal', 2000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'LAVADO';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Normal', 3000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EXPRESS';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Normal', 1500, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'SECADO';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Individual', 9000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EDREDON';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Matrimonial', 11000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EDREDON';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Kingsize', 12000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EDREDON';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Individual', 8000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EDRECOLCHA';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Matrimonial', 9000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EDRECOLCHA';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Kingsize', 10000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'EDRECOLCHA';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Individual', 8000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'COBERTOR';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Matrimonial', 9000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'COBERTOR';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Kingsize', 10000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'COBERTOR';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Único', 10000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'TENIS';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Único', 10000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'CHAMARRA';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Chica', 6000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'ALMOHADA';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Grande', 8000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'ALMOHADA';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Único', 6000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'TAPETE';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Único', 9000, NULL, 0, 0, 1 FROM servicio WHERE codigo = 'MOCHILA';

INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Normal', 1500, 500, 0, 0, 1 FROM servicio WHERE codigo = 'PLANCHADO';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Grande', 3000, 1000, 1, 0, 1 FROM servicio WHERE codigo = 'PLANCHADO';
INSERT INTO servicio_variante (servicio_id, nombre, precio_centavos, precio_comision_centavos,
                               es_grande, es_extra_grande, activo)
SELECT id, 'Extra-grande', 6000, 3000, 0, 1, 1 FROM servicio WHERE codigo = 'PLANCHADO';

-- 5.3 Empleadas (3); sin usuario_id: el administrador las vincula después.
-- Nombres sintéticos: el repositorio es público y no debe contener datos
-- reales del negocio (ADR-045).
INSERT INTO empleado (nombre, es_comisionista, recibe_sueldo, creado_at)
VALUES
    ('Empleada 1', 1, 1, CAST(strftime('%s','now') AS INTEGER) * 1000),
    ('Empleada 2', 1, 1, CAST(strftime('%s','now') AS INTEGER) * 1000),
    ('Empleada 3', 1, 0, CAST(strftime('%s','now') AS INTEGER) * 1000);

-- Promoción de miércoles para LAVADO (configurada, no se aplica en Fase 1)
INSERT INTO promocion (nombre, dia_semana, servicio_id, precio_promocional_kg_centavos,
                       requiere_pago_anticipado, vigente_desde, vigente_hasta, activo)
SELECT 'Miércoles $18/kg', 3, id, 1800, 1, '2026-01-01', NULL, 1
FROM servicio WHERE codigo = 'LAVADO';
