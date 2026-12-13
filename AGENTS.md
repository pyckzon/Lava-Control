# AGENTS.md

## Repo state
- **Fase 0 (baseline técnico) completada** y **Fase 1 completada en código**. Entregados: `shared` (dinero/peso/reloj), migraciones `V1`–`V8` (incluidas la migración Java `V6` de ADR-048, los tramos de planchado de ADR-049 y el índice de autorizaciones de ADR-052), auditoría encadenada SHA-256, identidad (setup, login, usuarios, roles, sesiones), datos del negocio, catálogo administrable (ADR-046), clientes con alta en línea desde la nota (ADR-047), planchado por tramos (ADR-049), órdenes completas (cálculo puro, folio, estados, persistencia, edición y autorizaciones de costura) y tickets de 80 mm con cola idempotente y reimpresión auditada (ADR-050, ADR-053). Pendiente solo operativo: validar el adaptador ESC/POS con la impresora física e instalar el paquete offline en la PC destino.
- **El repositorio es público: no debe contener datos reales.** La identidad del negocio (nombre, dirección, teléfono, lema) se captura en `/setup` y vive en la tabla `negocio` (ADR-045); la configuración solo lleva valores neutros. Los nombres de ejemplo en pruebas y migraciones son sintéticos.
- `docs/` es la fuente de verdad del producto: `docs/PLAN-MAESTRE.md` (arquitectura, reglas y ADR-001…ADR-053), `docs/FASE-1-ESPECIFICACION.md` (esquema, cálculo, seguridad, criterios de aceptación) y `docs/LISTA-DE-PRECIOS.md` (precios vigentes). Son documentos vivos.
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
- La base usa WAL, `synchronous=FULL`, `foreign_keys=on`, `busy_timeout=5000` y pool de **1 conexión**. Ese pool serializa las escrituras y es lo que mantiene lineal la cadena de auditoría; no lo aumentes.
- `lava.business` solo lleva valores neutros de respaldo. La identidad real se captura en `/setup` y se edita en `/negocio` (solo administrador).

## Product decisions
- Lee `docs/PLAN-MAESTRE.md` antes de cambiar alcance, reglas de dinero o arquitectura.
- Precios en `docs/LISTA-DE-PRECIOS.md`; solo el administrador puede cambiarlos.
- Reglas clave: mínimo 5 kg en lavado, secado mínimo $75, comisión $5/$10/$30, domicilio con margen 35%, la compra con tarjeta es gasto al comprarse y el pago a la tarjeta **no** es gasto.
- Dinero en centavos enteros; pesos en gramos.

## When adding code
- Sigue la arquitectura modular de `docs/PLAN-MAESTRE.md`; no inventes capas ni dependencias.
- Antes de implementar una fase, lee su especificación (`docs/FASE-1-ESPECIFICACION.md`).
- Toda tabla nueva entra por una migración `src/main/resources/db/migration/Vn__descripcion.sql`. Nunca edites una migración ya aplicada: agrega otra. La única excepción registrada fue `V2` antes de la primera publicación (`Fase 1` aún no se había instalado ni publicado); ya no aplica.
- **Nunca escribas datos reales en el repositorio:** ni direcciones, ni teléfonos, ni nombres de personas en migraciones, pruebas, plantillas o documentos. Usa datos sintéticos.
- **Sin pruebas no se acepta código:** unitarias por cada regla (normal, límite e inválido), integración contra SQLite en archivo, y MockMvc por cada regla de rol. Cobertura ≥ 80% global y ≥ 90% en dinero.
- Agrega pruebas por cada regla de dinero y actualiza este archivo si cambian los comandos.
- Toda decisión de alcance, dinero o arquitectura se registra como ADR en el plan.
