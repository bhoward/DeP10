package edu.depauw.dep10.simulator2.common;

import edu.depauw.dep10.util.Word;

/**
 * Describes an interrupt requested by a device at the given base address.
 */
public record Interrupt(Word base) {
}
