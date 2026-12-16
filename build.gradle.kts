plugins {
	java
	jacoco
	id("org.springframework.boot") version "4.2.0"
}

group = "com.lavacontrol"
version = "0.1.0-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(25)
	}
}

repositories {
	mavenCentral()
}

dependencies {
	implementation(platform("org.springframework.boot:spring-boot-dependencies:4.2.0"))

	implementation("org.springframework.boot:spring-boot-starter-web")
	implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("org.springframework.boot:spring-boot-starter-jdbc")
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-actuator")

	runtimeOnly("org.xerial:sqlite-jdbc:3.54.1.0")

	// Impresión de tickets (spec §14.1): versiones fijadas por el Architect.
	implementation("org.apache.pdfbox:pdfbox:3.0.7")
	implementation("com.github.anastaciocintra:escpos-coffee:4.1.0")
	// Código de barras Code128 del folio (verificado en Maven Central: 3.5.4).
	implementation("com.google.zxing:core:3.5.4")

	testImplementation("org.springframework.boot:spring-boot-starter-test")
	testImplementation("org.springframework.security:spring-security-test")
	// Reglas de arquitectura de §2 (Apache-2.0); versión verificada en Maven
	// Central: 1.5.1 es la última release.
	testImplementation("com.tngtech.archunit:archunit:1.5.1")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
	options.encoding = "UTF-8"
	options.compilerArgs.add("-parameters")
}

tasks.withType<Test> {
	useJUnitPlatform()
	finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
	dependsOn(tasks.test)
	reports {
		xml.required = true
		html.required = true
	}
}

tasks.jacocoTestCoverageVerification {
	violationRules {
		rule {
			limit {
				counter = "LINE"
				minimum = "0.80".toBigDecimal()
			}
		}
		rule {
			element = "CLASS"
			includes = listOf("com.lavacontrol.shared.*",
					"com.lavacontrol.catalogo.CalculadoraTramo",
					"com.lavacontrol.order.CalculadoraOrden",
					"com.lavacontrol.order.OrdenService",
					"com.lavacontrol.order.JdbcOrdenRepository")
			limit {
				counter = "LINE"
				minimum = "0.90".toBigDecimal()
			}
		}
		rule {
			// Ramas de CalculadoraOrden: 88/90 = 97.78% medida tras las
			// pruebas de corrección; las 2 ramas pendientes son los casos de
			// exhaustividad del enum que la validación rechaza antes (L-3).
			element = "CLASS"
			includes = listOf("com.lavacontrol.order.CalculadoraOrden")
			limit {
				counter = "BRANCH"
				minimum = "0.80".toBigDecimal()
			}
		}
		rule {
			// Órdenes (subcorte 2): servicio y repositorio con ≥90% de ramas.
			element = "CLASS"
			includes = listOf("com.lavacontrol.order.OrdenService",
					"com.lavacontrol.order.JdbcOrdenRepository")
			limit {
				counter = "BRANCH"
				minimum = "0.90".toBigDecimal()
			}
		}
	}
}

tasks.check {
	dependsOn(tasks.jacocoTestCoverageVerification)
}
