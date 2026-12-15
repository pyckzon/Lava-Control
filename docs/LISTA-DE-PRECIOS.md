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
| Tapete pequeño |            70.00 |
| Mochila |            90.00 |
|  |                  |

> Agrega las filas que falten. Si un artículo tiene variantes (tamaño, material), anótalas en Observaciones.

---

## 4. Planchado

**Se cobra por tramos según la cantidad de unidades de la orden.** Una prenda
normal cuenta 1 unidad; una prenda grande (vestido, prenda difícil) cuenta 2. El
tramo se busca con la suma de unidades de **toda la orden**, no línea por línea.

| Unidades | Precio al cliente |
|---:|---:|
| 1 | 15.00 |
| 2 | 30.00 |
| 3 | 45.00 |
| 4 | 60.00 |
| 5 | 75.00 |
| 6 | 70.00 |
| 7 | 85.00 |
| 8 | 100.00 |
| 9 | 115.00 |
| 10 | 120.00 |
| 11 | 135.00 |
| 12 | 120.00 |

- **13 unidades o más:** cada docena completa a $120 y el resto según la tabla
  (13 → $135, 24 → $240, 25 → $255).
- La tabla **no es monótona**: 10 unidades cuestan $120 y 11 cuestan $135; la
  docena vuelve a $120. Es intencional.
- **Planchado especial** (sotanas, vestidos muy grandes, manteles): **$60** al
  cliente y **$30** de comisión por pieza. **No** entra en los tramos: 5 normales
  + 1 especial = $75 + $60 = **$135**.
- **Comisión lineal por unidad:** **$5 por unidad**, sin descuento por volumen.
  Una prenda grande paga $10 porque son 2 unidades; una especial paga $30.
- La comisión se redondea **hacia arriba a peso entero**.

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
- [x] **Comisión:** **$5 por unidad**; la grande son 2 unidades ($10) y la especial paga $30.
- [x] **Planchado por tramos:** media docena $70 y docena $120 (ADR-049); el administrador edita los tramos.
- [x] **Planchado especial:** **$60** al cliente y **$30** de comisión; **no** cuenta dentro de la docena.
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
