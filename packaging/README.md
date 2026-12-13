# Empaquetado y despliegue de LavaControl (Windows offline)

Sin MSI/WiX, sin Docker y sin internet en runtime. La instalación es una carpeta
más un servicio de Windows (WinSW 2.14.2).

## Estructura del repositorio

```
packaging/
├─ build-app-image.ps1              # jpackage --type app-image (+ WinSW + carpetas)
├─ winsw/
│  ├─ LavaControlService.xml        # plantilla WinSW 2.14.2
│  └─ winsw.exe                     # WinSW 2.14.2 (local, NO se commitea)
└─ README.md
scripts/
└─verify-loopback.ps1              # comprueba que solo escuche en 127.0.0.1
                                    # (se copia al paquete generado)
```

## 0. Requisitos de la máquina de build (no la de producción)

La PC de destino **no necesita nada de esto**: sólo recibe la carpeta ya
generada. La build se hace una vez, en una máquina con internet:

- **JDK 25 con `jmods`** (`JAVA_HOME`).

  > **JEP 493:** desde Temurin 24 los archivos oficiales **ya no incluyen la
  > carpeta `jmods`**, y sin ella `jpackage` no puede crear la imagen
  > (`This JDK does not contain packaged modules`). Adoptium publica los jmods
  > como paquete aparte en la misma release:
  > `OpenJDK25U-jmods_x64_windows_hotspot_<versión>.zip`. Descárgalo una vez,
  > extrae su contenido y déjalo como carpeta `jmods` **dentro** del JDK 25
  > (p. ej. `%USERPROFILE%\.jdks\temurin-25.0.5.1\jmods\`). El script valida
  > esto antes de correr.

- **WinSW 2.14.2** una vez: descarga `WinSW-x64.exe` del release de
  [winsw/winsw](https://github.com/winsw/winsw/releases/tag/v2.14.2) y guárdalo
  como `packaging\winsw\winsw.exe` (está en `.gitignore`). Si falta, el script
  avisa y la imagen sale sin el servicio.

- El wrapper de Gradle (ya comprometido en el repo) y el jar:
  `.\gradlew.bat bootJar`.

## 1. Generar la app-image

```powershell
$env:JAVA_HOME = '<ruta del JDK 25 con jmods>'
.\gradlew.bat bootJar
.\packaging\build-app-image.ps1 -Version 0.1.0
```

El script:

1. Valida el jar, que `JAVA_HOME` sea JDK 25 **y** que tenga `jmods`.
2. Copia el jar a un directorio de entrada y corre
   `jpackage --type app-image` con un runtime recortado (`--jlink-options`).
   El arranque usa el `JarLauncher` del MANIFEST de Spring Boot (la clase real
   está en `BOOT-INF/classes`, no en la raíz del jar).
3. Si encuentra WinSW, lo copia como `LavaControlService.exe` junto con
   `LavaControlService.xml`; agrega `verify-loopback.ps1` y crea las carpetas
   `logs\`, `tickets\` y `tmp\`.
4. Deja el artefacto en **`build\app-image\LavaControl\`** (dentro de
   `build\`, que git ignora; nunca se commitean binarios).

Contenido y tamaño de referencia (versión 0.1.0): ≈ **222 MB** —
`LavaControl.exe` (lanzador), `app\` ≈ 46 MB (jar), `runtime\` ≈ 157 MB (JDK
recortado), `LavaControlService.exe` + `.xml` (WinSW), `logs\`, `tickets\`,
`tmp\`, `verify-loopback.ps1`.

`jpackage` produce un **directorio**, no un ZIP. Para llevarlo a la otra PC,
comprímelo (una sola vez, con internet):

```powershell
Compress-Archive -Path .\build\app-image\LavaControl -DestinationPath .\build\LavaControl-0.1.0.zip
```

> El ZIP de Windows **no conserva carpetas vacías**: por eso la instalación
> (siguiente sección) crea `logs\`, `tickets\` y `tmp\` si no existen.

## 2. Instalación en la PC destino (una vez, sin internet)

Layout final:

```
C:\LavaControl\
├─ LavaControl.exe           <- lanzador de jpackage
├─ app\, runtime\            <- app-image
├─ LavaControlService.exe    <- WinSW renombrado
├─ LavaControlService.xml    <- mismo nombre que el exe de WinSW
├─ verify-loopback.ps1
├─ lava-control.db           <- LAVA_DB_PATH (se crea en el primer arranque)
├─ logs\, tickets\, tmp\
```

Abre PowerShell **como Administrador**:

```powershell
cd C:\
# 1) Descomprime el ZIP para que quede en C:\LavaControl (o renombra la carpeta)
# 2) Crea las carpetas de trabajo por si el ZIP no las trae:
New-Item -ItemType Directory -Force C:\LavaControl\logs, C:\LavaControl\tickets, C:\LavaControl\tmp | Out-Null
# 3) Permisos mínimos para el servicio (LOCAL SERVICE escribe sólo aquí):
icacls C:\LavaControl /grant "*S-1-5-19:(OI)(CI)M" /T /C
# 4) Instalar y arrancar el servicio:
cd C:\LavaControl
.\LavaControlService.exe install
.\LavaControlService.exe start
Get-Service LavaControl          # debe decir Running / Automatic
# 5) Verificación:
(Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content
.\verify-loopback.ps1 -Port 8080 # debe reportar "solo escucha en 127.0.0.1"
```

Después abre `http://127.0.0.1:8080` en el navegador: en una base vacía la
app redirige a `/setup` (primer administrador y datos del negocio). Detén el
servicio y arráncalo de nuevo para confirmar que sobrevive un reinicio
(`net stop LavaControl` / `net start LavaControl`), o simplemente reinicia la
PC: el servicio es `Automatic` con `delayedAutoStart`.

### Privilegios (mínimos y documentados)

- El servicio corre como **LOCAL SERVICE** (`NT AUTHORITY\LocalService`), no
  como Sistema local: sin credenciales de red de máquina y con acceso sólo a
  `C:\LavaControl` (paso 3 del `icacls`, obligatorio).
- `TEMP`/`TMP` del servicio apuntan a `C:\LavaControl\tmp` (no depende de
  `C:\Windows\Temp` ni del perfil del usuario).
- **Contingencia:** si el servicio arranca pero la app falla por permisos
  (revisa `logs\`), detén el servicio, borra el bloque `<serviceaccount>` de
  `LavaControlService.xml` y reinstala (`.\LavaControlService.exe uninstall`
  y `install`). Volvería a correr como Sistema local: más privilegios, sólo
  como último recurso.
- Instalar/desinstalar el servicio siempre requiere Administrador; operar la
  app no.

## 3. Variables de entorno (WinSW)

Definidas en `LavaControlService.xml` con `<env name="..." value="..."/>`.
WinSW expande `%BASE%` (= carpeta del servicio); **todos los valores son
absolutos**, así `lava-control.db` y `tickets\` caen junto al servicio y nunca
en `System32`. WinSW lee estas variables **al iniciar**: cualquier cambio
requiere reiniciar el servicio.

| Variable | Valor en el servicio | Descripción |
|---|---|---|
| `LAVA_DB_PATH` | `%BASE%\lava-control.db` | Archivo SQLite |
| `LAVA_PORT` | `8080` | Puerto HTTP (la app escucha solo en `127.0.0.1`) |
| `LAVA_PRINT_MODE` | `pdf` | `pdf`, `escpos` o `fake` (nunca `fake` en producción) |
| `LAVA_TICKET_OUTPUT_DIR` | `%BASE%\tickets` | Carpeta de los PDF del ticket |
| `TEMP` / `TMP` | `%BASE%\tmp` | Temporales de la JVM y del servicio |

Opcionales (no van en el XML; se agregan como otro `<env>` si hace falta y
reinician el servicio):

| Variable | Default | Descripción |
|---|---|---|
| `LAVA_PRINTER_NAME` | vacío | Nombre de la impresora ESC/POS; obligatorio con `escpos` |
| `LAVA_PAPER_WIDTH_MM` | `80` | Ancho de papel del ticket (ADR-050) |
| `LAVA_TICKET_COLUMNS` | `48` | Columnas de la retícula (48 = 80 mm) |

## 4. Tickets de 80 mm y papel (ADR-050, ADR-053)

- **Modo por defecto `pdf`:** cada ticket se guarda como
  `C:\LavaControl\tickets\LAV-AAAA-000001-CLIENTE.pdf` (las reimpresiones
  agregan `-R2`, `-R3`… para no pisar el original).
- **Cambiar el rollo de papel:** es físico; no hay que reiniciar nada.
- **Cambiar a impresora ESC/POS:** agrega
  `<env name="LAVA_PRINT_MODE" value="escpos"/>` y
  `<env name="LAVA_PRINTER_NAME" value="Nombre De La Impresora"/>` en el XML
  y reinicia el servicio (el env se lee al arrancar). Valida primero con una
  impresora de prueba; si falla, vuelve a `pdf` (contingencia) y sigue
  operando.

## 5. Actualizar y hacer rollback (sin internet)

La BD vive **dentro** de la carpeta del servicio: no la borres ni la dejes en
la carpeta vieja. Procedimiento (todo detenido):

```powershell
# --- Actualizar ---
net stop LavaControl
# a) Respaldo previo (mínimo):
Copy-Item C:\LavaControl\lava-control.db C:\LavaControl\lava-control-antes.db
# b) Descomprime la versión nueva en C:\LavaControl.nueva
# c) Conserva estado dentro del paquete nuevo:
Copy-Item C:\LavaControl\lava-control.db* C:\LavaControl.nueva\
Copy-Item C:\LavaControl\LavaControlService.exe, C:\LavaControl\LavaControlService.xml, C:\LavaControl\verify-loopback.ps1 C:\LavaControl.nueva\
# d) Permisos LOCAL SERVICE en la carpeta nueva:
icacls C:\LavaControl.nueva /grant "*S-1-5-19:(OI)(CI)M" /T /C
# e) Intercambio (el servicio apunta a la misma ruta: NO hay que reinstalar):
Rename-Item C:\LavaControl C:\LavaControl-0.1.0
Rename-Item C:\LavaControl.nueva C:\LavaControl
# f) Arranque y verificación:
net start LavaControl
(Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content
```

**Rollback:** `net stop LavaControl`, vuelve a intercambiar los nombres de las
dos carpetas y `net start LavaControl`. La carpeta anterior conserva la BD
previa **sin migrar**; si la versión nueva aplicó una migración, al volver
arrancas con ese archivo. Conserva la carpeta anterior al menos 24 h.

> Flyway **no revierte** migraciones: por eso el rollback restaura la carpeta
> con la BD anterior, no sólo los binarios.

## 6. Respaldo y restauración

Procedimiento completo en `docs/OPERACION-WINDOWS.md`. Resumen:

- **Respaldo:** detén el servicio (cierre limpio hace checkpoint del WAL),
  copia `lava-control.db` y calcula SHA-256; llévalo a USB.
- **Restauración:** detén el servicio, reemplaza el `.db`, arranca.
- `VACUUM INTO` solo si hay un `sqlite3.exe` disponible; no se distribuye con
  la app.

## 7. Comandos útiles

| Acción | Comando |
|---|---|
| Estado | `Get-Service LavaControl` |
| Salud | `(Invoke-WebRequest http://127.0.0.1:8080/actuator/health -UseBasicParsing).Content` |
| Logs | `Get-Content .\logs\LavaControl.out.log -Tail 50` |
| Reinicio | `.\LavaControlService.exe restart` |
| Ver enlace | `.\verify-loopback.ps1 -Port 8080` |
| Detener | `net stop LavaControl` |

Notas de operación:

- WinSW 2.14.2 **no** tiene rotación por tamaño: `<log mode="roll">` mueve el
  log a `*.old` **al arrancar** el servicio. Para conservar histórico,
  respalda `logs\`.
- Al detener el servicio, el lanzador baja al proceso que tiene el puerto:
  tras `net stop` no debe quedar nada escuchando en `8080`
  (`Get-NetTCPConnection -LocalPort 8080 -State Listen` debe devolver vacío).
