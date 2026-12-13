# Runbook operativo — LavaControl en Windows

*Para el dueño de la lavandería y soporte. Sin jerga de TI.*

---

## 1. Instalación offline

### Requisitos

- Windows 11, una sola PC, sin internet durante la operación.
- Carpeta con la app-image de `jpackage` y el servicio WinSW 2.14.2.
- Usuario estándar para operar; Administrador solo para instalar el servicio.
- Rollo térmico de **80 mm** (48 columnas); el papel se cambia sin reiniciar el servicio.

### Layout esperado

```
C:\LavaControl\
├─ LavaControl.exe           <- lanzador de la aplicación (jpackage)
├─ app\, runtime\            <- app-image
├─ LavaControlService.exe    <- WinSW renombrado
├─ LavaControlService.xml    <- mismo nombre que el exe de WinSW
├─ verify-loopback.ps1       <- verificación de que no se expone a la red
├─ lava-control.db
├─ logs\                     <- logs del servicio (WinSW)
├─ tickets\                  <- PDF de los tickets
└─ tmp\                      <- temporales del servicio
```

### Instalación (una sola vez)

1. Copia la carpeta a `C:\LavaControl\`.
2. Abre PowerShell **como Administrador** y ejecuta:

   ```powershell
   cd C:\
   New-Item -ItemType Directory -Force C:\LavaControl\logs, C:\LavaControl\tickets, C:\LavaControl\tmp | Out-Null
   icacls C:\LavaControl /grant "*S-1-5-19:(OI)(CI)M" /T /C
   cd C:\LavaControl
   .\LavaControlService.exe install
   .\LavaControlService.exe start
   Get-Service LavaControl
   ```

   El paso de `icacls` es **obligatorio**: le da a la cuenta del servicio
   permiso de escritura sólo en esa carpeta.

3. Verifica antes de entregarlo:

   ```powershell
   (Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content   # debe decir "UP"
   .\verify-loopback.ps1 -Port 8080   # debe decir que sólo escucha en 127.0.0.1
   ```

4. En el primer arranque, Flyway crea la base y aplica las migraciones
   (V1–V8). La conexión usa WAL, `synchronous=FULL`, `foreign_keys=on` y
   `busy_timeout`.

### Configuración inicial (una sola vez)

La instalación **no trae datos del negocio ni usuarios**: el repositorio no
contiene información real. Al abrir `http://127.0.0.1:8080` por primera vez, el
sistema redirige a `/setup`, donde se capturan:

- **Datos del negocio:** nombre, dirección, teléfono y lema. Son los que
  aparecen impresos en el ticket.
- **Primer administrador:** nombre, usuario y contraseña (mínimo 8
  caracteres para el administrador; 5 para Operador y Soporte). No hay
  contraseña por defecto ni cuenta inicial: hasta no completar `/setup` no
  existe ningún usuario.

El envío es atómico: si un dato es inválido no se guarda nada. Al terminar,
`/setup` deja de existir y los datos se editan después en `/negocio` (solo el
administrador), con registro en la auditoría.

> Escribe estos datos con cuidado: la dirección y el teléfono se imprimen en
> cada ticket, y cambiarlos después queda auditado pero no reimprime tickets
> anteriores.

> El servicio corre con **privilegios mínimos: la cuenta LOCAL SERVICE**, con
> escritura sólo en `C:\LavaControl`. Si algún día necesitas otra cosa (por
> ejemplo una impresora de red que pida credenciales de red), pide el cambio a
> soporte: no edites el XML sin reinstalar el servicio.

---

## 2. Arranque, parada y reinicio

| Acción | Comando |
|---|---|
| Arrancar | `net start LavaControl` |
| Detener | `net stop LavaControl` |
| Reiniciar | `.\LavaControlService.exe restart` |
| Estado | `Get-Service LavaControl` |

### Verificar que está vivo

```powershell
# Salud de la aplicación (debe responder {"status":"UP"})
(Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content

# Que no se esté exponiendo a la red local
C:\LavaControl\verify-loopback.ps1 -Port 8080
```

Debe reportar que solo escucha en `127.0.0.1`. Abre `http://127.0.0.1:8080`.

> En la PC de desarrollo (con el repositorio) el mismo script está en
> `scripts\verify-loopback.ps1`; en la PC destino va dentro de la carpeta del
> servicio.

### Evitar que la PC se suspenda

```powershell
powercfg /change standby-timeout-ac 0
powercfg /change hibernate-timeout-ac 0
powercfg /change disk-timeout-ac 0
```

---

## 3. Logs

- WinSW 2.14.2 escribe `logs\LavaControl.out.log` y `logs\LavaControl.err.log`.
- `<log mode="roll">` mueve el log a `*.old` **al arrancar el servicio**; no hay
  rotación por tamaño en WinSW 2.x.
- Para conservar histórico, respalda `logs\` antes de reiniciar o programa una
  copia mensual.

---

## 4. Actualización y rollback sin internet

La base vive **dentro** de `C:\LavaControl`: el procedimiento la conserva
dentro del paquete nuevo. Todo con el servicio detenido.

### Actualizar

```powershell
net stop LavaControl
# a) Respaldo previo (mínimo):
Copy-Item C:\LavaControl\lava-control.db C:\LavaControl\lava-control-antes.db
# b) Descomprime la versión nueva en C:\LavaControl.nueva
# c) Conserva estado y servicio dentro del paquete nuevo:
Copy-Item C:\LavaControl\lava-control.db* C:\LavaControl.nueva\
Copy-Item C:\LavaControl\LavaControlService.exe, C:\LavaControl\LavaControlService.xml, C:\LavaControl\verify-loopback.ps1 C:\LavaControl.nueva\
# d) Permisos de la cuenta del servicio en la carpeta nueva:
icacls C:\LavaControl.nueva /grant "*S-1-5-19:(OI)(CI)M" /T /C
# e) Intercambio de carpetas (la ruta del servicio no cambia: NO se reinstala):
Rename-Item C:\LavaControl C:\LavaControl-0.1.0
Rename-Item C:\LavaControl.nueva C:\LavaControl
# f) Arranque y verificación:
net start LavaControl
(Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content
```

### Rollback

1. `net stop LavaControl`.
2. Vuelve a intercambiar los nombres de las dos carpetas
   (`C:\LavaControl` ↔ `C:\LavaControl-0.1.0`).
3. `net start LavaControl`.
4. Si la versión nueva aplicó migraciones, al volver estás usando la carpeta
   anterior con su base **sin migrar**: **Flyway no revierte**.

> Conserva la carpeta anterior al menos 24 h. Nunca borres la carpeta vieja
> sin confirmar primero que la nueva arranca y responde.

---

## 5. Respaldo y restauración de SQLite

> Frecuencia recomendada: diario, al cerrar.

### Respaldo

1. Detén el servicio (el cierre limpio hace checkpoint del WAL):

   ```powershell
   net stop LavaControl
   ```

2. Copia la base con fecha y calcula su hash:

   ```powershell
   Copy-Item .\lava-control.db .\lava-control-20261208.db
   Get-FileHash .\lava-control-20261208.db -Algorithm SHA256 |
     Out-File .\lava-control-20261208.sha256.txt
   ```

3. Copia el `.db` y el `.sha256.txt` a un USB.
4. Arranca: `net start LavaControl`.

> `VACUUM INTO` es opcional y solo si tienes `sqlite3.exe`; no se distribuye con
> la aplicación. Copiar la base con el servicio detenido es suficiente.

### Restauración

1. `net stop LavaControl`.
2. `Copy-Item .\lava-control-20261208.db .\lava-control.db -Force`.
3. `net start LavaControl`.
4. Verifica folios y totales en la app.

### Verificar integridad del respaldo

```powershell
Get-FileHash .\lava-control-20261208.db -Algorithm SHA256
```

Debe coincidir con el `.sha256.txt`.

---

## 6. Tickets, papel de 80 mm e impresión

### El rollo de 80 mm se cambia sin tocar nada

El rollo térmico es de **80 mm (48 columnas)** y se cambia **físicamente**:
abres la impresora, pones el rollo nuevo y sigues. No hay que reiniciar el
servicio ni tocar la computadora. El tamaño del papel queda fijo en la
aplicación (`LAVA_PAPER_WIDTH_MM=80`, `LAVA_TICKET_COLUMNS=48`); si alguna vez
soporte cambia esa configuración, se hace en `LavaControlService.xml` y
reiniciando el servicio.

### Dónde quedan los tickets

Con el modo por defecto (`pdf`), cada ticket se guarda en:

```
C:\LavaControl\tickets\LAV-AAAA-000001-CLIENTE.pdf
```

Las reimpresiones agregan `-R2`, `-R3`… al nombre, así nunca se pisa el
original. Para imprimir, abre el PDF y mándalo a la impresora.

### Si falla la impresora

1. Revisa cable USB y corriente.
2. En la app, usa **Reimprimir**; si el modo es `pdf`, el archivo queda en
   `C:\LavaControl\tickets\`.
3. **Contingencia:** cambia `LAVA_PRINT_MODE` a `pdf` en
   `LavaControlService.xml`, reinicia el servicio
   (`.\LavaControlService.exe restart`) y sigue operando; imprime los PDF
   después. El envío de configuración ocurre **al arrancar**: cualquier cambio
   en el XML exige reiniciar.
4. `fake` solo para pruebas, nunca en producción.

> No uses "Microsoft Print to PDF" desde el navegador: abre un diálogo y no es
> determinista.

---

## 7. Mantenimiento mensual

- [ ] `Get-Service LavaControl` en `Running` y `Automatic`.
- [ ] `(Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content` responde `UP`.
- [ ] `C:\LavaControl\verify-loopback.ps1 -Port 8080` sigue reportando sólo loopback.
- [ ] Respaldo con hash y copia a USB.
- [ ] Revisar espacio libre donde vive `lava-control.db`.
- [ ] Revisar `logs\LavaControl.err.log` por errores repetidos.
- [ ] Confirmar que `powercfg` sigue sin suspensión.
- [ ] Probar una reimpresión de una orden reciente (el PDF debe caer en `tickets\`).

---

## 8. Soporte de emergencia

| Síntoma | Acción |
|---|---|
| El servicio no arranca | Revisar `logs\LavaControl.err.log`; `.\LavaControlService.exe uninstall` y volver a `install` |
| El servicio arranca pero la app muere (permisos) | `logs\` dirá si LOCAL SERVICE no puede escribir: verifica el `icacls` de la instalación; de emergencia, quita el bloque `<serviceaccount>` del XML y reinstala (vuelve a Sistema local) |
| No responde en `127.0.0.1:8080` | `Get-NetTCPConnection -LocalPort 8080 -State Listen`; revisar logs |
| Puerto ocupado tras un reinicio | Nadie debería quedar escuchando tras `net stop`; reinicia la PC y reporta a soporte con `Get-Process LavaControl` |
| Base bloqueada | Verifica que solo haya una instancia; no abras el `.db` con otras herramientas |
| Disco lleno | Respalda y rota `logs\`; revisa el tamaño de `lava-control.db` y de `tickets\` |
| La impresora imprime basura | Revisa `LAVA_PRINT_MODE` (`pdf`, `escpos`, `fake`) y la tabla CP858 |
| Los PDF no aparecen en `tickets\` | Revisa `LAVA_TICKET_OUTPUT_DIR` en el XML (debe ser `%BASE%\tickets`) y reinicia |
| Olvidé la contraseña del administrador | No hay recuperación por correo; contacta a soporte para el procedimiento de reset local |

---

*Basado en ADR-031, ADR-032, ADR-033, ADR-034, ADR-050 y ADR-053. Actualizado: 2026-12-13.*
