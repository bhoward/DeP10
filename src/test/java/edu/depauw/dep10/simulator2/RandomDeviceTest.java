package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.common.MemoryDevice;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.RandomDevice;
import edu.depauw.dep10.simulator2.dep10.RandomSource;
import edu.depauw.dep10.simulator2.dep10.SeededSource;
import edu.depauw.dep10.simulator2.pep10.Pep10DebugState;
import edu.depauw.dep10.simulator2.pep10.Pep10Machine;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/** Tests of the random number device. */
public class RandomDeviceTest {
    private static final Word BASE = Word.of(0xFFC0);

    private static void zeroMemory(MemoryDevice memory) {
        for (int i = 0; i < memory.size(); i++) {
            memory.loadB(Word.of(i), UByte.of(0));
        }
    }

    private static Pep10DebugState stateWith(RandomSource source) {
        var state = new Pep10Machine().initDebug(RandomDeviceTest::zeroMemory);
        state.mount(BASE, new RandomDevice(BASE, source));
        state.getStep();
        return state;
    }

    private static int read(State state) throws Fault {
        return state.readW(BASE).value();
    }

    private static void seed(State state, int value) throws Fault {
        state.writeW(BASE.plus(RandomDevice.SEED), Word.of(value));
    }

    private static List<Integer> expected(long seed, int count) {
        var random = new Random(seed);
        var result = new ArrayList<Integer>();
        for (int i = 0; i < count; i++) {
            result.add(random.nextInt() >>> 16);
        }
        return result;
    }

    @Test
    public void seededValuesMatchJavaRandom() throws Fault {
        var state = stateWith(new SeededSource(42));
        assertEquals(expected(42, 3), List.of(read(state), read(state), read(state)));
    }

    @Test
    public void lowByteComesFromTheLatch() throws Fault {
        var state = stateWith(new SeededSource(42));
        var high = state.readB(BASE);
        var low = state.readB(BASE.plus(1));
        assertEquals(low, state.readB(BASE.plus(1)));
        assertEquals(expected(42, 1).get(0), high.with(low).value());
    }

    @Test
    public void statusIsReady() throws Fault {
        var state = stateWith(new SeededSource(42));
        assertEquals(1, state.readB(BASE.plus(RandomDevice.STATUS)).value());
    }

    @Test
    public void writingTheSeedRestartsTheSequence() throws Fault {
        var state = stateWith(new SeededSource(42));
        seed(state, 7);
        assertEquals(expected(7, 1).get(0), read(state));
    }

    @Test
    public void undoneReadsRepeatEvenWithEntropy() throws Fault {
        var state = stateWith(RandomSource.entropy());
        var first = read(state);
        var one = state.getStep();
        var second = read(state);
        var two = state.getStep();

        two.undo(state);
        one.undo(state);

        assertEquals(first, read(state));
        assertEquals(second, read(state));
    }

    @Test
    public void undoingASeedRestoresTheSequence() throws Fault {
        var state = stateWith(new SeededSource(42));
        read(state);
        state.getStep();
        seed(state, 7);
        var seeding = state.getStep();

        seeding.undo(state);

        assertEquals(expected(42, 2).get(1), read(state));
    }

    @Test
    public void debugMachineUsesTheDefaultSeed() throws Fault {
        var state = new Dep10Machine().initDebug(RandomDeviceTest::zeroMemory);
        assertEquals(expected(SeededSource.DEFAULT_SEED, 1).get(0), state.readW(Dep10Machine.RANDOM).value());
    }

    @Test
    public void normalMachineUsesAGivenSeed() throws Fault {
        var machine = new Dep10Machine(System.in, System.out, System.err, 42L);
        var state = machine.init(RandomDeviceTest::zeroMemory);
        assertEquals(expected(42, 1).get(0), state.readW(Dep10Machine.RANDOM).value());
    }

    @Test
    public void normalMachineIsUnpredictableWithoutASeed() throws Fault {
        var first = new Dep10Machine().init(RandomDeviceTest::zeroMemory);
        var second = new Dep10Machine().init(RandomDeviceTest::zeroMemory);
        var a = new ArrayList<Integer>();
        var b = new ArrayList<Integer>();
        for (int i = 0; i < 8; i++) {
            a.add(first.readW(Dep10Machine.RANDOM).value());
            b.add(second.readW(Dep10Machine.RANDOM).value());
        }
        assertNotEquals(a, b);
    }
}
