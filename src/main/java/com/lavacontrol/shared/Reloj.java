package com.lavacontrol.shared;

import java.time.Instant;

/**
 * Reloj inyectable para que las pruebas sean deterministas.
 */
public interface Reloj {

	Instant ahora();

}
