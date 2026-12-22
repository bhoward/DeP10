package edu.depauw.dep10.simulator2.dep10;

/**
 * A repeatable source, using the algorithm documented for
 * {@link java.util.Random}. A seed gives the same values as the top 16 bits of
 * each step of a Random with that seed.
 */
public class SeededSource implements RandomSource {
    public static final long DEFAULT_SEED = 0;

    private static final long MULTIPLIER = 0x5DEECE66DL;
    private static final long ADDEND = 0xBL;
    private static final long MASK = (1L << 48) - 1;

    private long state;

    public SeededSource(long seed) {
        reseed(seed);
    }

    @Override
    public int nextWord() {
        state = (state * MULTIPLIER + ADDEND) & MASK;
        return (int) (state >>> 32);
    }

    @Override
    public Runnable reseed(long seed) {
        var oldState = state;
        state = (seed ^ MULTIPLIER) & MASK;
        return () -> state = oldState;
    }
}
