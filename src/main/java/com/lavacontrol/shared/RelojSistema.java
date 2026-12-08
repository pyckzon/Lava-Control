package com.lavacontrol.shared;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Reloj basado en {@link Clock#systemUTC()}; acepta un {@link Clock} para
 * congelar la hora en pruebas.
 */
public final class RelojSistema implements Reloj {

	private final Clock clock;

	public RelojSistema() {
		this(Clock.systemUTC());
	}

	public RelojSistema(Clock clock) {
		this.clock = Objects.requireNonNull(clock, "el reloj no puede ser nulo");
	}

	@Override
	public Instant ahora() {
		return clock.instant();
	}

}
