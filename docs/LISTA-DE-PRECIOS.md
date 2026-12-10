# Lista de precios — Limpio & Liso Lavandería

**Precios vigentes.** Los capturó el dueño y se revisaron el 2026-12-06. Las celdas vacías de tintorería y costura son intencionales: tintorería no se ofrece por ahora y costura se cotiza por trabajo.

- Moneda: **MXN**
- IVA: **16% incluido** en todos los precios (no se suma aparte)
- Precios con centavos permitidos (ej. `35.50`); el sistema los guarda en centavos
- Los precios solo los modifica el administrador

> Ejemplo de cómo llenar: `Lavado de ropa | 35.00 | 5 | Sí`. Borra la fila de ejemplo al terminar.

---

## 1. Lavado y secado por kilo

| Servicio               | Precio por kg | Mínimo (kg) | ¿Aplica promoción de miércoles? |
|------------------------|--------------:|---:|---|
| Lavado de ropa         |         20.00 | 5 | Sí |
| Lavado express         |         30.00 | 5 | No |
| Secado                 |         15.00 | 5 (mínimo por monto: $75) | No |

> **Secado:** se pesa **ya seco** y se cobra a $15/kg; si el peso seco da menos de 5 kg, se cobra el mínimo de **$75** (5 kg × $15)

**Promoción de miércoles:** precio por kg promocional: **$18.00** (actual; el administrador puede cambiarlo). Solo lavado de ropa, pago total anticipado en efectivo o transferencia.

---

## 2. Edredones, edrecolchas y cobertores (por tamaño)

| Artículo | Individual | Matrimonial | Kingsize |
|---|-----------:|------------:|---------:|
| Edredón |      90.00 |      110.00 |   120.00 |
| Edrecolcha |         80.00 |          90.00 |      100.00 |
| Cobertor |            80.00 |            90.00 |       100.00 |

> Si algún artículo no maneja los tres tamaños, deja la celda vacía y anótalo en Observaciones.

---

## 3. Piezas

| Artículo | Precio por pieza |
|---|-----------------:|
| Tenis |           100.00 |
| Chamarra |           100.00 |
| Almohada chica |            60.00 |
| Almohada grande |            80.00 |
| Tapete pequeño |            60.00 |
| Mochila |            90.00 |
|  |                  |

> Agrega las filas que falten. Si un artículo tiene variantes (tamaño, material), anótalas en Observaciones.

---

## 4. Planchado

| Concepto            | Precio al cliente | Comisión a la empleada |
|---------------------|------------------:|-----------------------:|
| Pieza normal        |             15.00 |                   5.00 |
| Pieza grande        |             30.00 |                  10.00 |
| Pieza extra-grande  |             60.00 |                  30.00 |

- La comisión se redondea **hacia arriba a peso entero**.
- La pieza grande se cobra y se comisiona al doble de la normal.
- La **pieza extra-grande** es un **precio fijo** para prendas difíciles de planchar: sotanas, vestidos muy largos o grandes y manteles. **No es un múltiplo**; se cobra $60 y se comisionan $30.

---

## 5. Tintorería (artículos fijos) — **no disponible por ahora**

> **No se ofrece todavía.** Se agregará en el futuro; la tabla queda como plantilla para cuando se active.

| Artículo | Precio |
|---|---:|
| Traje (saco + pantalón) |  |
| Saco |  |
| Pantalón de vestir |  |
| Vestido |  |
| Abrigo |  |
| Blusa |  |
| Camisa |  |
| Falda |  |
|  |  |
|  |  |

> Cuando se active, la tintorería se manejará con **precio fijo por artículo**. Agrega todos los artículos que cobres.

---

## 6. Costura (precio variable)

> **Disponible, pero sin catálogo fijo.** El precio varía según el trabajo; el operador lo captura y el administrador lo autoriza. La tabla es solo una guía.

| Servicio | Precio mínimo | Precio máximo | Notas |
|---|---:|---:|---|
| Ajuste de bastilla |  |  |  |
| Cambio de cierre |  |  |  |
| Ajuste de cintura |  |  |  |
|  |  |  |  |

> En costura el operador **captura el precio** y el administrador lo **autoriza**. El rango es orientativo para evitar errores.

---

## 7. Servicio a domicilio

| Parámetro |     Valor | ¿Se puede cambiar? |
|---|----------:|---|
| Kilómetros: se toman de Google Maps (solo ida) |         — | No |
| Factor de viaje (recoger y entregar, ida y vuelta) |         4 | Sí, admin |
| Rendimiento del vehículo (km/l) |         8 | Sí, admin |
| Precio de la gasolina (por litro) |     24.00 | Sí, admin |
| Margen de mantenimiento |       35% | Sí, admin |
| **Mínimo de cobro** | **30.00** | Sí, admin |

Fórmula: `(km × 4 / 8) × 24 × 1.35`, con mínimo de **$30.00**.

---

## 8. Datos del negocio (para el ticket)

| Dato | Valor |
|---|---|
| Nombre | Limpio & Liso Lavandería |
| Dirección | Calle Ejemplo #000 |
| Teléfono | 000 000 0000 |
| Lema | "Nosotros lo hacemos por ti" |

---

## 9. Observaciones y pendientes

- ¿Qué prendas cuentan como planchado "grande"? R: las difíciles (sotanas, vestidos largos/grandes, manteles) son **extra-grande**
- ¿La tintorería incluye servicio de planchado o se cobra aparte? (futuro)
- ¿Hay algún servicio que no esté en esta lista?
- ¿Los precios son los mismos para lavado y tintorería o hay diferencias por sucursal/día?

**Revisión 2026-12-06 — resuelto:**

- [x] **Secado:** mínimo **$75** (5 kg × $15).
- [x] **Comisión:** **$5 normal / $10 grande / $30 extra-grande**.
- [x] **Extra-grande:** precio **fijo $60** y comisión **$30**; no es múltiplo.
- [x] **Domicilio:** **35%** de mantenimiento (×1.35).
- [x] **Cobertor:** $80 / $90 / $100.

**Pendiente:**

- Tintorería: **no disponible por ahora**; se agregará en el futuro.
- Costura: **disponible sin catálogo fijo**; precio variable autorizado por el administrador.

---

## 10. Autorización

| Concepto | Nombre | Fecha |
|---|---|---|
| Precios definidos por | Dueño | 2026-12-06 |
| Revisado por | Arquitecto | 2026-12-06 |
