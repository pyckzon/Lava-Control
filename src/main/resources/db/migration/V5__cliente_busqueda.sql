-- V5: búsqueda de clientes por nombre sin acentos (ADR-047, spec §5.5).
--
-- SQLite no sabe comparar "María" con "maria": `lower()` solo pliega ASCII y no
-- existe `unaccent`. La aplicación guarda `nombre_normalizado` (sin acentos, en
-- minúsculas y con los espacios colapsados) al crear o editar un cliente, y
-- busca contra esa columna, así que en el mostrador da igual si la operadora
-- escribe con acentos o sin ellos.
--
-- El `UPDATE` de abajo solo cubre filas anteriores a esta migración: en la
-- práctica no hay ninguna, porque los clientes se empiezan a capturar con este
-- corte. `lower()` no quita acentos, así que una fila hipotética quedaría sin
-- normalizar hasta su próxima edición.

ALTER TABLE cliente ADD COLUMN nombre_normalizado TEXT NOT NULL DEFAULT '';

UPDATE cliente SET nombre_normalizado = lower(nombre);

CREATE INDEX ix_cliente_nombre_norm ON cliente(nombre_normalizado);
