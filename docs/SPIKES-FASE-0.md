# Spikes de Fase 0 — Lava-Control

Registro de verificación técnica de la Fase 0. Cada spike indica qué se
verificó, con qué versión y qué queda pendiente. Solo se marca **verificado**
lo que se ejecutó en esta máquina; lo demás es **recomendación** sujeta a
prueba.

Entorno de referencia: Windows 11, Intel i5 4.ª gen, 8 GB RAM, SSD 250 GB,
Temurin 25.0.5.1, Gradle 9.9.3, Spring Boot 4.2.0, SQLite 3.54.1.0.

---

## 1. Baseline de compilación y arranque — verificado

| Prueba | Comando | Resultado |
|---|---|---|
| Pruebas | `.\gradlew.bat clean test` | `BUILD SUCCESSFUL` |
| Verificación | `.\gradlew.bat check` | `BUILD SUCCESSFUL` |
| Empaquetado | `.\gradlew.bat bootJar` | `build\libs\lava-control-0.1.0-SNAPSHOT.jar` |
| Arranque | jar con Temurin 25 | `Started LavaControlApplication` |
| Login | `GET /login` | `200` |
| Salud | `GET /actuator/health` | `200` `UP` |
| Bind | `Get-NetTCPConnection -LocalPort 18083 -State Listen` | `127.0.0.1` únicamente |
| LAN | `GET http://192.168.0.101:18083/login` | no conecta (correcto) |
| Flyway | arranque con `smoke3.db` | `Database: jdbc:sqlite:... (SQLite 3.54)`; crea `flyway_schema_history`; 0 migraciones |

Decisión asociada: ADR-031 (loopback).

---

## 2. Impresión térmica 80 mm — investigado, pendiente impresora física

### Librerías

| Artefacto | Versión | Licencia | Estado |
|---|---|---|---|
| `com.github.anastaciocintra:escpos-coffee` | 4.1.0 (2021, tag 2024) | MIT | Vigente |
| `org.apache.pdfbox:pdfbox` | 3.0.8 (2026-07) | Apache-2.0 | Vigente |

`escpos-coffee` compila para Java 8 y no usa APIs internas: compatible con
Java 25 **en papel**. No hay declaración oficial de pruebas en 25.

### Cómo se imprime en Windows

- `escpos-coffee` **no** habla USB directo: usa `javax.print`
  (`PrinterOutputStream` sobre el `PrintService` del driver). No requiere
  administrador para imprimir; instalar el driver sí lo requiere.
- Descartado el acceso USB raw (`javax.usb`/libusb/WinUSB): exige driver
  WinUSB con permisos de administrador y librerías nativas.
- Riesgo a validar con la impresora real: que el driver no transforme los
  bytes ESC/POS. Usar un driver genérico de texto que no los filtre.

### Diseño del adaptador (ADR-032)

```
TicketDoc (modelo neutral)
├── EscPosTicketPrinter   → PrinterOutputStream (impresora real)
├── PdfTicketPrinter      → PDFBox + ${LAVA_TICKET_OUTPUT_DIR}
└── FakeTicketPrinter     → captura bytes/texto para pruebas
```

- Pruebas deterministas: golden de bytes en hexadecimal y golden de texto
  UTF-8. Para PDF, assert con `PDFTextStripper`.
- **No** usar `PrinterJob` → "Microsoft Print to PDF": abre diálogo y depende
  del driver; no es determinista.

### Riesgos abiertos

- Ancho fijado por ADR-050: 80 mm, **48 columnas** Font A (64 en Font B).
  Falta confirmar el modelo concreto.
- Charset: fijar `CP858_Euro` (tabla 19), con CP850 de respaldo; evitar
  comillas curvas, guion largo, elipsis y viñetas.
- `PrinterOutputStream` imprime en otro hilo y por defecto **solo registra**
  las excepciones: configurar `setUncaughtException` y usar la cola
  `ticket_impresion.estado` (ADR-006) con un solo intento en vuelo.
- Reimpresión auditada; nunca reintento ciego (evita duplicados).

**Pendiente:** probar con la impresora física del dueño (modelo por confirmar)
y validar el driver y la tabla CP858. El ancho ya está decidido: 80 mm y 48
columnas (ADR-050).

---

## 3. Instalación offline como servicio de Windows — investigado

### Opciones

| Opción | Admin | Auto-reinicio | Logs | Actualización |
|---|---|---|---|---|
| `jpackage --type app-image` + WinSW 2.14.2 (MIT) | una vez | sí (SCM) | roll por tamaño | mover directorio + `winsw restart` |
| `jpackage --type msi` + WinSW | una vez (WiX 3+) | sí | igual | MSI rígido; rollback caro |
| NSSM | una vez | sí | sí | no verificado (sitio respondió 503) |
| Tarea programada al inicio de sesión | no (a verificar) | pobre | básico | editar la tarea |
| Servicio nativo (procrun) | una vez | sí | sí | más piezas |

**Recomendación:** `jpackage --type app-image` + **WinSW**, sin WiX y sin
internet. El runtime Java 25 viaja dentro de `runtime/`; el paquete es un ZIP
portable.

### Runtime recortado (`jlink`)

Módulos medidos con `jdeps` sobre el jar actual (JDK 25.0.5.1):

```
java.base, java.compiler, java.desktop, java.instrument, java.management,
java.naming, java.net.http, java.prefs, java.scripting, java.security.jgss,
java.sql, jdk.jfr, jdk.unsupported
```

`java.desktop` (javax.print/AWT), `java.sql` y `jdk.unsupported` ya están.
Re-ejecutar `jdeps` tras añadir `escpos-coffee` y PDFBox.

> Nota: `jdeps` sobre el fat jar suelto solo detecta `java.base`; hay que
> apuntar al classpath de `BOOT-INF/lib/*`.
> `jpackage` en JDK 25 no incluye *service bindings*: agregar
> `--jlink-options "--bind-services"` (junto con `--strip-debug`,
> `--no-header-files`, `--no-man-pages`).

### Operación

- `powercfg /change standby-timeout-ac 0`, `hibernate-timeout-ac 0`,
  `disk-timeout-ac 0` durante la instalación: la caja no debe suspenderse a
  media venta.
- WinSW espera 15 s por defecto y luego mata el proceso: subir
  `<stoptimeout>30sec</stoptimeout>` para el apagado limpio de Spring y el
  checkpoint del WAL.
- Corte de energía: SQLite recupera el WAL al reabrir y `synchronous=FULL`
  protege los commits ya confirmados.
- Actualización: conservar `LavaControl-vX.Y.Z/` completo; antes de migrar la
  base, `VACUUM INTO` + SHA-256. Rollback = revertir el puntero, `winsw
  restart` y restaurar el respaldo si la migración ya se aplicó.

**Pendiente:** ejecutar la instalación real en un equipo limpio sin internet
y medir arranque en frío.

---

## 4. Migraciones de esquema — decidido (ADR-034)

**Decisión: Flyway 12.11.0**, la versión que administra el BOM de
`spring-boot-dependencies:4.2.0`, con `spring-boot-starter-flyway` y el
`sqlite-jdbc` ya presente. Forward-only, archivos `db/migration/Vn__nombre.sql`.

Verificado en Maven Central:

- `spring-boot-starter-flyway:4.2.0` existe y arrastra `spring-boot-flyway`.
- `flyway-core:12.11.0` (809.726 B, 517 clases) incluye
  `org/flywaydb/core/internal/database/sqlite/SQLiteDatabaseType` y lo
  registra en `META-INF/services/org.flywaydb.core.extensibility.Plugin`.

Descartado:

- `flyway-database-nc-sqlite`: es el motor **Native Connectors** (preview),
  no la vía JDBC normal. El sufijo `nc` significa *Native Connectors*.
- Runner propio: tendría que replicar checksums con fallo cerrado, historial
  en la misma transacción que el DDL, recuperación tras crash, baseline,
  rechazo de downgrades y bloqueo con `BEGIN IMMEDIATE`; más riesgo que
  Flyway en un sistema de dinero.

Reglas de uso:

- Nunca editar una migración ya aplicada: agregar una nueva versión.
- No escribir `BEGIN`/`COMMIT` dentro de una migración (Flyway ya transacciona).
- SQLite no soporta migraciones concurrentes; un solo escritor.
- `baseline-on-migrate` queda en `false`: una base sin historial falla en vez
  de asumirse versionada.
- Antes de migrar en producción: `VACUUM INTO` + SHA-256.

Riesgo aceptado: Flyway 12.11 se probó con `sqlite-jdbc` 3.50.3.0 y aquí se
usa 3.54.1.0. Es API JDBC estándar; se valida con la prueba de integración
`MigrationWiringTests`.

**Verificado el 2026-12-08** en archivo real con WAL:

```
Database: jdbc:sqlite:...\smoke3.db?journal_mode=WAL&synchronous=FULL&... (SQLite 3.54)
Schema history table "main"."flyway_schema_history" does not exist yet
Successfully validated 0 migrations
Creating Schema History table "main"."flyway_schema_history" ...
Schema "main" is up to date. No migration necessary.
```

`MigrationWiringTests` pasa (consulta `sqlite_master` y encuentra la tabla).
El jar creció de 43.003.159 B a 43.890.773 B (+0,85 MB). Flyway avisa
"No migrations found" mientras el esquema esté vacío; desaparece con la
primera migración de Fase 1.

---

## 5. Respaldo y restauración — pendiente

Criterio a verificar: `VACUUM INTO` a una ruta local y a USB, hash SHA-256,
verificación por restauración real (no solo por existencia del archivo) y
recaptura desde tickets impresos como último recurso (ADR-008).
