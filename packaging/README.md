# Empaquetado y despliegue de LavaControl (Windows offline)

Sin MSI/WiX, sin Docker y sin internet en runtime. La instalación es una carpeta
más un servicio de Windows (WinSW 2.14.2).

## Estructura del repositorio

```
packaging/
├─ build-app-image.ps1              # jpackage --type app-image
├─ winsw/
│  └─ LavaControlService.xml        # plantilla WinSW 2.14.2
└─ README.md
scripts/
└─ verify-loopback.ps1              # comprueba que solo escuche en 127.0.0.1
```

## 1. Generar la app-image

Requiere JDK 25 en `JAVA_HOME` y el jar ya construido.

```powershell
.\gradlew.bat bootJar
.\packaging\build-app-image.ps1 `
    -Jar build\libs\lava-control-0.1.0-SNAPSHOT.jar `
    -Version 0.1.0 `
    -OutputDir .\dist
```

El script:

1. Valida el jar, `JAVA_HOME` y `jpackage`.
2. Copia el jar a un directorio de entrada.
3. Ejecuta `jpackage --type app-image` con un runtime recortado
   (`--jlink-options`); no se genera un runtime aparte.
4. Deja `.\dist\LavaControl\` con `LavaControl.exe` (lanzador), `app\` y
   `runtime\`.

`jpackage` produce un **directorio**, no un ZIP. Para distribuir offline,
comprime ese directorio con `Compress-Archive`.

## 2. Instalar el servicio WinSW

Copia `winsw.exe` (WinSW 2.14.2) a la carpeta de la app-image y **renómbralo a
`LavaControlService.exe`**. Copia `LavaControlService.xml` junto a él. El XML
debe llamarse igual que el ejecutable de WinSW.

```
C:\LavaControl\
├─ LavaControl.exe           <- lanzador de jpackage
├─ app\, runtime\            <- app-image
├─ LavaControlService.exe    <- WinSW renombrado
├─ LavaControlService.xml
├─ lava-control.db
├─ logs\
└─ tickets\
```

No renombres WinSW a `LavaControl.exe`: ese nombre ya lo usa el lanzador de
jpackage y se produciría un bucle.

```powershell
# Ejecutar como Administrador, desde C:\LavaControl
.\LavaControlService.exe install
.\LavaControlService.exe start
Get-Service LavaControl
```

- El servicio se llama **LavaControl** y arranca `%BASE%\LavaControl.exe`.
- Escucha solo en `127.0.0.1:8080`.
- Reinicio automático ante fallo (10 s de espera).
- WinSW 2.14.2 **no** tiene rotación por tamaño: `<log mode="roll">` rota el
  log al arrancar el servicio. Para conservar histórico, respalda `logs\`.

Desinstalar:

```powershell
.\LavaControlService.exe stop
.\LavaControlService.exe uninstall
```

## 3. Actualizar y hacer rollback (sin internet)

1. `.\LavaControlService.exe stop`.
2. Renombra la carpeta actual: `Rename-Item C:\LavaControl C:\LavaControl-0.1.0`.
3. Descomprime la versión nueva en `C:\LavaControl`.
4. Copia `LavaControlService.exe` y `LavaControlService.xml`.
5. `.\LavaControlService.exe install` y `start`.

**Rollback:** detén el servicio, renombra la carpeta nueva y restaura el nombre
de la anterior; vuelve a `install`. Conserva la carpeta anterior al menos 24 h.

> Si la versión nueva aplicó una migración, restaura también el respaldo de la
> base de datos anterior: Flyway no revierte migraciones.

## 4. Variables de entorno (WinSW)

Definidas en `LavaControlService.xml` con `<env name="..." value="..."/>`:

| Variable | Default | Descripción |
|---|---|---|
| `LAVA_DB_PATH` | `%BASE%\lava-control.db` | Archivo SQLite |
| `LAVA_PORT` | `8080` | Puerto HTTP (solo `127.0.0.1`) |
| `LAVA_PRINT_MODE` | `pdf` | `pdf`, `escpos` o `fake` |

## 5. Respaldo y restauración

Procedimiento completo en `docs/OPERACION-WINDOWS.md`. Resumen:

- **Respaldo:** detén el servicio (cierre limpio hace checkpoint del WAL),
  copia `lava-control.db` y calcula SHA-256.
- **Restauración:** detén el servicio, reemplaza el `.db`, arranca.
- `VACUUM INTO` solo si hay un `sqlite3.exe` disponible; no se distribuye con
  la app.

## 6. Comandos útiles

| Acción | Comando |
|---|---|
| Estado | `Get-Service LavaControl` |
| Logs | `Get-Content .\logs\LavaControl.out.log -Tail 50` |
| Reinicio | `.\LavaControlService.exe restart` |
| Ver enlace | `.\scripts\verify-loopback.ps1 -Port 8080` |
| Detener | `net stop LavaControl` |
