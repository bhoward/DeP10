package edu.depauw.dep10.simulator2.dep10;

import java.util.ArrayDeque;

import edu.depauw.dep10.simulator2.Action;
import edu.depauw.dep10.simulator2.DebugState;
import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.common.BaseState;
import edu.depauw.dep10.simulator2.common.Device;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * A random number generator as a memory-mapped device.
 * <p>
 * Layout, as byte offsets from the base address:
 * <ul>
 * <li>0 and 1: data, read only, high byte first. Reading offset 0 takes a new
 * value and latches it; offset 1 reads the low byte of the latched value.</li>
 * <li>2 and 3: seed, write only, high byte first. Writing offset 3 reseeds the
 * source, which has no effect on a source without seeds.</li>
 * <li>4: status, read only. Always 1 (a value is ready).</li>
 * </ul>
 * In debug mode each change is recorded as an {@link Action}. Undoing a read
 * keeps the value, so that stepping forward again gives the same number even if
 * the source cannot be rewound.
 */
public class RandomDevice implements Device {
    public static final int SIZE = 16;
    public static final int DATA = 0;
    public static final int SEED = 2;
    public static final int STATUS = 4;

    private final Word base;
    private final RandomSource source;
    /** Values given back by stepping backward, to be read again first. */
    private final ArrayDeque<Integer> replay = new ArrayDeque<>();
    private int latch = 0;
    private int seedHigh = 0;

    /**
     * @param baseAddress where the device is mounted
     * @param source      where its numbers come from
     */
    public RandomDevice(Word baseAddress, RandomSource source) {
        this.base = baseAddress;
        this.source = source;
    }

    private int offset(Word address) {
        return (address.value() - base.value()) & 0xFFFF;
    }

    @Override
    public void tick(BaseState state) {
        // Values are ready at once
    }

    @Override
    public boolean canFetchB(Word address) {
        return false;
    }

    @Override
    public boolean canReadB(Word address) {
        int off = offset(address);
        return off == DATA || off == DATA + 1 || off == STATUS;
    }

    @Override
    public boolean canWriteB(Word address) {
        int off = offset(address);
        return off == SEED || off == SEED + 1;
    }

    @Override
    public UByte fetchB(Word address) throws Fault {
        throw new Fault("Cannot execute from the random number device");
    }

    @Override
    public UByte readB(Word address) throws Fault {
        int off = offset(address);
        if (off == DATA) {
            latch = replay.isEmpty() ? source.nextWord() : replay.pop();
            return UByte.of(latch >> 8);
        } else if (off == DATA + 1) {
            return UByte.of(latch);
        } else if (off == STATUS) {
            return UByte.of(1);
        }
        throw new Fault("Nothing to read in the random number device at offset " + off);
    }

    @Override
    public UByte readB(Word address, DebugState state) throws Fault {
        var oldLatch = latch;
        var result = readB(address);
        if (offset(address) == DATA) {
            var value = latch;
            record(state, "random: read %04X".formatted(value), () -> {
                replay.push(value);
                latch = oldLatch;
            });
        }
        return result;
    }

    @Override
    public void writeB(Word address, UByte value) throws Fault {
        write(address, value);
    }

    @Override
    public void writeB(Word address, UByte value, DebugState state) throws Fault {
        var undo = write(address, value);
        record(state, "random: seed byte %02X".formatted(value.value()), undo);
    }

    /** Perform a write and return the action that reverses it. */
    private Runnable write(Word address, UByte value) throws Fault {
        int off = offset(address);
        if (off == SEED) {
            var oldSeedHigh = seedHigh;
            seedHigh = value.value();
            return () -> seedHigh = oldSeedHigh;
        } else if (off == SEED + 1) {
            var undoSource = source.reseed((seedHigh << 8) | value.value());
            if (undoSource == null) {
                return () -> {
                };
            }
            // A new seed starts a new sequence, so forget the saved values
            var oldReplay = new ArrayDeque<>(replay);
            replay.clear();
            return () -> {
                undoSource.run();
                replay.clear();
                replay.addAll(oldReplay);
            };
        }
        throw new Fault("Cannot write to the random number device at offset " + off);
    }

    private static void record(DebugState state, String trace, Runnable undo) {
        state.record(new Action() {
            @Override
            public void undo(DebugState s) {
                undo.run();
            }

            @Override
            public String getTrace() {
                return trace;
            }
        });
    }
}
