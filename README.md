# Lava-Control

Sistema de control para **Limpio & Liso Lavandería**: órdenes, cobros, caja, comisiones, gastos, costos y reportes. Diseñado **local-first**: corre en una sola PC con Windows 11, sin internet y sin nube en la primera versión.

## Estado

**Fase 0 — baseline técnico listo.** La aplicación Spring Boot compila, pasa las pruebas y arranca. Aún no hay funcionalidad de negocio ni esquema de base de datos.

La documentación del producto está en:

- [`docs/PLAN-MAESTRE.md`](docs/PLAN-MAESTRE.md) — alcance, reglas de negocio, arquitectura, roadmap y ADR.
- [`docs/LISTA-DE-PRECIOS.md`](docs/LISTA-DE-PRECIOS.md) — precios vigentes.
- [`docs/FASE-1-ESPECIFICACION.md`](docs/FASE-1-ESPECIFICACION.md) — especificación técnica de la Fase 1 (esquema, cálculo, tickets, seguridad).
- [`docs/UX-FASE-1.md`](docs/UX-FASE-1.md) — flujos, wireframes, copy y accesibilidad de la Fase 1.
- [`docs/OPERACION-WINDOWS.md`](docs/OPERACION-WINDOWS.md) — instalación, servicio, respaldo y diagnóstico en Windows.
- [`docs/SPIKES-FASE-0.md`](docs/SPIKES-FASE-0.md) — verificación técnica del baseline.

## Stack

- Java 25 (LTS) + Spring Boot 4.2
- Thymeleaf + HTMX (server-rendered, sin SPA)
- Spring Security, Spring JDBC (`JdbcClient`)
- Flyway 12.11 (migraciones forward-only en `src/main/resources/db/migration`)
- SQLite con WAL
- Gradle (Kotlin DSL) con wrapper

Sin JPA, sin Kafka, sin microservicios y sin Docker en producción.

## Requisitos

- Windows 11
- JDK 25 (Gradle lo resuelve con el toolchain; también puedes instalarlo con `temurin-25`)
- 8 GB de RAM

## Comandos

Desde la raíz del repositorio, en PowerShell:

```powershell
.\gradlew.bat build      # compilar y ejecutar pruebas
.\gradlew.bat test       # solo pruebas
.\gradlew.bat bootRun    # ejecutar en desarrollo
.\gradlew.bat bootJar    # generar el jar en build\libs
```

Una sola prueba:

```powershell
.\gradlew.bat test --tests "com.lavacontrol.LavaControlApplicationTests"
```

El `java` del PATH puede ser una versión anterior. Para ejecutar el jar, usa el JDK 25:

```powershell
& "$env:USERPROFILE\.jdks\temurin-25.0.5.1\bin\java.exe" -jar build\libs\lava-control-0.1.0-SNAPSHOT.jar
```

La aplicación queda en `http://127.0.0.1:8080` (solo loopback).

## Configuración

| Variable | Default | Descripción |
|---|---|---|
| `LAVA_PORT` | `8080` | Puerto HTTP |
| `LAVA_DB_PATH` | `./lava-control.db` | Archivo SQLite |

La base usa WAL, `synchronous=FULL`, llaves foráneas activas y un pool de una conexión (SQLite tiene un solo escritor).

## Licencia

Ver [`LICENSE`](LICENSE).
