# AGENTS.md

## Repo state
- **Fase 0 (baseline técnico) completada.** La aplicación Spring Boot compila, pasa pruebas y arranca en `http://127.0.0.1:8080`. Todavía **no hay lógica de negocio, controladores propios, usuarios ni tablas de negocio**. Quedan pendientes el spike con la impresora física y la instalación offline; ninguno bloquea la Fase 1.
- **Fase 1 especificada, aún sin implementar:** `docs/FASE-1-ESPECIFICACION.md` define esquema `V1`, datos iniciales `V2`, cálculo, folio, estados, tickets, seguridad y criterios de aceptación.
- `docs/` es la fuente de verdad del producto: `docs/PLAN-MAESTRE.md` (arquitectura y reglas) y `docs/LISTA-DE-PRECIOS.md` (precios vigentes). Son documentos vivos.
- El esqueleto anterior (`lyl.robotina`, Java 27, Modulith M1, Lombok, docker-compose) fue eliminado. No lo reintroduzcas.
- The default branch is `Master` (capital M), not `main`.
- IntelliJ project metadata (`.idea/`) is local and untracked.

## Toolchain
- **Java 25 (LTS)** vía toolchain de Gradle. El `java` del PATH es Temurin 21: no ejecutes el jar con `java` a secas; usa `.\gradlew.bat` o apunta al JDK 25.
- **Spring Boot 4.2.0**, Thymeleaf + HTMX, Spring Security, Spring JDBC (`JdbcClient`), Flyway 12.11, SQLite (WAL), Actuator.
- **Sin JPA/Hibernate, sin Kafka, sin microservicios, sin Docker en producción, sin Lombok.**
- Gradle 9.9.3 con wrapper comprometido. Foojay resuelve el JDK 25 si no está instalado.

## Build, test and run commands
Ejecutar desde la raíz del repositorio en PowerShell:

- Build completo (incluye pruebas): `.\gradlew.bat build`
- Pruebas: `.\gradlew.bat test`
- Una sola prueba: `.\gradlew.bat test --tests "com.lavacontrol.LavaControlApplicationTests"`
- Ejecutar en desarrollo: `.\gradlew.bat bootRun`
- Empaquetar: `.\gradlew.bat bootJar` → `build\libs\lava-control-0.1.0-SNAPSHOT.jar`
- Ejecutar el jar (JDK 25): `& "$env:USERPROFILE\.jdks\temurin-25.0.5.1\bin\java.exe" -jar build\libs\lava-control-0.1.0-SNAPSHOT.jar`

## Runtime configuration
- `LAVA_PORT` — puerto HTTP (default `8080`).
- `LAVA_DB_PATH` — ruta del archivo SQLite (default `./lava-control.db`).
- El servidor escucha **solo en `127.0.0.1`**. No lo expongas a la LAN.
- La base usa WAL, `synchronous=FULL`, `foreign_keys=on`, `busy_timeout=5000` y pool de 1 conexión.

## Product decisions
- Lee `docs/PLAN-MAESTRE.md` antes de cambiar alcance, reglas de dinero o arquitectura.
- Precios en `docs/LISTA-DE-PRECIOS.md`; solo el administrador puede cambiarlos.
- Reglas clave: mínimo 5 kg en lavado, secado mínimo $75, comisión $5/$10/$30, domicilio con margen 35%, la compra con tarjeta es gasto al comprarse y el pago a la tarjeta **no** es gasto.
- Dinero en centavos enteros; pesos en gramos.

## When adding code
- Sigue la arquitectura modular de `docs/PLAN-MAESTRE.md`; no inventes capas ni dependencias.
- Antes de implementar una fase, lee su especificación (`docs/FASE-1-ESPECIFICACION.md`).
- Toda tabla nueva entra por una migración `src/main/resources/db/migration/Vn__descripcion.sql`. Nunca edites una migración ya aplicada: agrega otra.
- **Sin pruebas no se acepta código:** unitarias por cada regla (normal, límite e inválido), integración contra SQLite en archivo, y MockMvc por cada regla de rol. Cobertura ≥ 80% global y ≥ 90% en dinero.
- Agrega pruebas por cada regla de dinero y actualiza este archivo si cambian los comandos.
- Toda decisión de alcance, dinero o arquitectura se registra como ADR en el plan.
