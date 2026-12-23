package edu.depauw.dep10.simulator2.dep10;

import java.security.SecureRandom;

/**
 * Where the numbers of a {@link RandomDevice} come from.
 */
public interface RandomSource {
    /**
     * @return the next value, from 0 to 0xFFFF
     */
    int nextWord();

    /**
     * Restart the sequence from the given seed, if this source supports seeds.
     * 
     * @param seed
     * @return an action that undoes the reseed, or null if the seed was ignored
     */
    default Runnable reseed(long seed) {
        return null;
    }

    /**
     * @return an unpredictable source that ignores seeds
     */
    static RandomSource entropy() {
        var random = new SecureRandom();
        return () -> random.nextInt(0x10000);
    }
}
