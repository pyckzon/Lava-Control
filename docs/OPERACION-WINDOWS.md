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
├─ lava-control.db
├─ logs\
└─ tickets\
```

### Instalación (una sola vez)

1. Copia la carpeta a `C:\LavaControl\`.
2. Abre PowerShell **como Administrador** y ejecuta:

   ```powershell
   cd C:\LavaControl
   .\LavaControlService.exe install
   .\LavaControlService.exe start
   Get-Service LavaControl
   ```

3. En el primer arranque, Flyway crea la base y aplica las migraciones. La
   conexión usa WAL, `synchronous=FULL`, `foreign_keys=on` y `busy_timeout`.

### Configuración inicial (una sola vez)

La instalación **no trae datos del negocio ni usuarios**: el repositorio no
contiene información real. Al abrir `http://127.0.0.1:8080` por primera vez, el
sistema redirige a `/setup`, donde se capturan:

- **Datos del negocio:** nombre, dirección, teléfono y lema. Son los que
  aparecen impresos en el ticket.
- **Primer administrador:** nombre, usuario y contraseña (mínimo 12
  caracteres). No hay contraseña por defecto.

El envío es atómico: si un dato es inválido no se guarda nada. Al terminar,
`/setup` deja de existir y los datos se editan después en `/negocio` (solo el
administrador), con registro en la auditoría.

> Escribe estos datos con cuidado: la dirección y el teléfono se imprimen en
> cada ticket, y cambiarlos después queda auditado pero no reimprime tickets
> anteriores.

> El servicio corre como **Sistema local**. No lo cambies salvo que necesites
> una impresora de red concreta.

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
.\scripts\verify-loopback.ps1 -Port 8080
```

Debe reportar que solo escucha en `127.0.0.1`. Abre `http://127.0.0.1:8080`.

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

### Actualizar

1. `.\LavaControlService.exe stop`.
2. `Rename-Item C:\LavaControl C:\LavaControl-0.1.0`.
3. Descomprime la versión nueva en `C:\LavaControl`.
4. Copia `LavaControlService.exe` y `LavaControlService.xml`.
5. `.\LavaControlService.exe install` y `start`.

### Rollback

1. `.\LavaControlService.exe stop`.
2. Renombra la carpeta nueva y restaura el nombre de la anterior.
3. `.\LavaControlService.exe install` y `start`.
4. Si la versión nueva aplicó migraciones, restaura el respaldo de la base
   anterior: **Flyway no revierte**.

> Conserva la carpeta anterior al menos 24 h.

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

## 6. Si falla la impresora

1. Revisa cable USB y corriente.
2. En la app, usa **Reimprimir**; si el modo es `pdf`, el archivo queda en
   `tickets\`.
3. Contingencia: cambia `LAVA_PRINT_MODE` a `pdf` en `LavaControlService.xml`,
   reinicia el servicio y sigue operando; imprime los PDF después.
4. `fake` solo para pruebas, nunca en producción.

> No uses "Microsoft Print to PDF" desde el navegador: abre un diálogo y no es
> determinista.

---

## 7. Mantenimiento mensual

- [ ] `Get-Service LavaControl` en `Running` y `Automatic`.
- [ ] Respaldo con hash y copia a USB.
- [ ] Revisar espacio libre donde vive `lava-control.db`.
- [ ] Revisar `logs\LavaControl.err.log` por errores repetidos.
- [ ] Confirmar que `powercfg` sigue sin suspensión.
- [ ] Probar una reimpresión de una orden reciente.

---

## 8. Soporte de emergencia

| Síntoma | Acción |
|---|---|
| El servicio no arranca | Revisar `logs\LavaControl.err.log`; `.\LavaControlService.exe uninstall` y volver a `install` |
| No responde en `127.0.0.1:8080` | `Get-NetTCPConnection -LocalPort 8080 -State Listen`; revisar logs |
| Base bloqueada | Verifica que solo haya una instancia; no abras el `.db` con otras herramientas |
| Disco lleno | Respalda y rota `logs\`; revisa el tamaño de `lava-control.db` |
| La impresora imprime basura | Revisa `LAVA_PRINT_MODE` (`pdf`, `escpos`, `fake`) y la tabla CP858 |
| Olvidé la contraseña del administrador | No hay recuperación por correo; contacta a soporte para el procedimiento de reset local |

---

*Basado en ADR-031, ADR-032, ADR-033 y ADR-034. Actualizado: 2026-12-08.*
