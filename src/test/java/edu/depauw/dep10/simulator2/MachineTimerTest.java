package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of the timer that Dep10Machine mounts at Dep10Machine.TIMER: a user
 * program is interrupted when the countdown runs out, with the timer as the
 * cause. The program is a run of NOPs at 0x0000 and the trap handler is a lone
 * SRET at 0x0100. The initial SP is 0xFB8F, so the trap frame starts at 0xFB82.
 */
public class MachineTimerTest {
    private static final int FRAME = 0xFB82;
    private static final String PROGRAM = "07 07 07 07 07 07 07 07 [0100] 02 [FFF7] 01 00 [FFF9] 00 00 FB 8F";

    private final Dep10Machine machine = new Dep10Machine();
    private Dep10State state;

    @BeforeEach
    public void setUp() {
        var image = new Pep10Image();
        image.addString(PROGRAM);
        state = machine.init(memory -> {
            for (int i = 0; i < memory.size(); i++) {
                memory.loadB(Word.of(i), UByte.of(0));
            }
            image.loadInto(memory);
        });
    }

    private void step() throws Fault {
        machine.fetch(state).execute(state);
        state.tick();
    }

    @Test
    public void theTimerIsMountedAndReadsAsZero() throws Fault {
        assertEquals(0, state.readW(Dep10Machine.TIMER).value());
    }

    @Test
    public void aUserProgramIsInterruptedWhenTheCountdownRunsOut() throws Fault {
        state.writeW(Dep10Machine.TIMER, Word.of(3));
        state.setSupervisor(false);
        step();
        step();
        step();
        var op = machine.fetch(state); // the timer has run out
        assertEquals("SRET", op.getMnemonic());
        assertTrue(state.isSupervisor());
        assertEquals(0, state.readW(Word.of(FRAME + 9)).value()); // IR1 = 0 means a device
        assertEquals(Dep10Machine.TIMER.value(), state.readW(Word.of(FRAME + 11)).value()); // operand = its base
        assertEquals(3, state.readW(Word.of(FRAME + 5)).value()); // resume after the third NOP
    }

    @Test
    public void aTimerThatWasNeverSetDoesNotInterrupt() throws Fault {
        state.setSupervisor(false);
        for (int i = 0; i < 8; i++) {
            step();
        }
        assertFalse(state.isSupervisor());
        assertEquals(8, state.getPC().value());
    }
}
