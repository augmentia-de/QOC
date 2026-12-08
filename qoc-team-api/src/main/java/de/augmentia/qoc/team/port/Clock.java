package de.augmentia.qoc.team.port;

import java.time.Instant;

/** Testable time source. */
public interface Clock {

    Instant now();
}
