package com.lavacontrol;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Reglas de dependencia de §2 verificadas con ArchUnit 1.5.1 (versión
 * verificada en Maven Central): {@code shared} es la base, {@code ticket}
 * no conoce a {@code order} ni a los demás módulos (ADR-053) y el dominio
 * no importa web ni servlet fuera de los paquetes {@code *.web}.
 *
 * <p>Solo se importan las clases de producción: las pruebas no son
 * arquitectura.</p>
 */
class ArquitecturaModulosTest {

	private static final JavaClasses PRODUCCION = new ClassFileImporter()
		.withImportOption(new ImportOption.DoNotIncludeTests())
		.importPackages("com.lavacontrol");

	@Test
	void sharedNoDependeDeNingunModuloDeNegocio() {
		noClasses().that().resideInAPackage("com.lavacontrol.shared..")
			.should().dependOnClassesThat().resideInAnyPackage(
					"com.lavacontrol.order..", "com.lavacontrol.ticket..",
					"com.lavacontrol.catalogo..", "com.lavacontrol.clientes..",
					"com.lavacontrol.identity..", "com.lavacontrol.negocio..",
					"com.lavacontrol.audit..")
			.because("shared es la base: no depende de ningún módulo de negocio (spec §2)")
			.check(PRODUCCION);
	}

	@Test
	void ticketNoDependeDeOrderCatalogoClientesIdentidadNiNegocio() {
		noClasses().that().resideInAPackage("com.lavacontrol.ticket..")
			.should().dependOnClassesThat().resideInAnyPackage(
					"com.lavacontrol.order..", "com.lavacontrol.catalogo..",
					"com.lavacontrol.clientes..", "com.lavacontrol.identity..",
					"com.lavacontrol.negocio..")
			.because("ticket recibe el TicketDoc ya construido y pide el folio por "
					+ "TicketDocuments: solo depende de shared y audit (ADR-053)")
			.check(PRODUCCION);
	}

	@Test
	void elDominioNoImportaWebNiServletFueraDeLosPaquetesWeb() {
		noClasses().that().resideOutsideOfPackage("..web..")
			.should().dependOnClassesThat().resideInAnyPackage(
					"org.springframework.web..", "org.thymeleaf..", "jakarta.servlet..")
			.because("el dominio no importa web, thymeleaf ni servlet: los controladores "
					+ "viven en *.web (spec §2)")
			.check(PRODUCCION);
	}

	@Test
	void losTiposPurosDeTicketsNoDependenDeSpring() {
		// "domain sin Spring" aplicado a los paquetes nuevos sin refactor de
		// los módulos existentes: el contrato y el renderizador de tickets
		// son tipos puros (revisión M-5c; la regla completa sobre la capa
		// domain queda pendiente del split domain/infrastructure de §7.3).
		noClasses().that().resideInAPackage("com.lavacontrol.ticket")
			.and().haveNameMatching(
					"com\\.lavacontrol\\.ticket\\.(Ticket(Doc|Copy|Printer|PrintException"
							+ "|Documents|Renderer)|EstadoTrabajo|TrabajoImpresion)")
			.should().dependOnClassesThat().resideInAPackage("org.springframework..")
			.because("los tipos puros del dominio de tickets no dependen de Spring")
			.check(PRODUCCION);
	}

}
