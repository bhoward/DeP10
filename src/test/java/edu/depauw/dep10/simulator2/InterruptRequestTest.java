package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.common.BaseState;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.dep10.TimerDevice;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of device interrupt requests: a request is a level that the machine
 * polls before each user-mode instruction, a trap sets P, and SRET restores
 * the mode that was interrupted.
 *
 * The user program is a run of NOPs at 0x0000, and the trap handler is a lone
 * SRET at 0x0100. The initial SP is 0xFB8F, so a trap frame starts at 0xFB82.
 */
public class InterruptRequestTest {
    private static final Word BASE = Word.of(0xFF30);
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
        ((BaseState) state).mount(BASE, new TimerDevice(BASE));
    }

    private Operation step() throws Fault {
        var op = machine.fetch(state);
        op.execute(state);
        state.tick();
        return op;
    }

    private void startTimer(int ticks) throws Fault {
        state.writeW(BASE, Word.of(ticks));
    }

    @Test
    public void theMachineStartsInSupervisorMode() {
        assertTrue(state.isSupervisor());
    }

    @Test
    public void anExpiryInUserModeTrapsWithTheDeviceAsTheCause() throws Fault {
        startTimer(2);
        state.setSupervisor(false);
        step();
        step();
        var op = machine.fetch(state); // the third fetch finds the timer expired
        assertEquals("SRET", op.getMnemonic()); // the first instruction of the handler
        assertTrue(state.isSupervisor());
        assertEquals(0, state.readW(Word.of(FRAME + 9)).value()); // saved IR1: 0 means a device
        assertEquals(BASE.value(), state.readW(Word.of(FRAME + 11)).value()); // saved operand: its base
        assertEquals(0x00, state.readB(Word.of(FRAME)).value()); // P was clear when interrupted
        assertEquals(2, state.readW(Word.of(FRAME + 5)).value()); // saved PC
    }

    @Test
    public void anExpiryInSupervisorModeWaits() throws Fault {
        startTimer(1);
        for (int i = 0; i < 4; i++) {
            step();
        }
        assertEquals(4, state.getPC().value()); // no trap: still running the NOPs
        assertTrue(state.isSupervisor());
        state.setSupervisor(false);
        var op = machine.fetch(state);
        assertEquals("SRET", op.getMnemonic());
        assertEquals(4, state.readW(Word.of(FRAME + 5)).value());
    }

    @Test
    public void aTimerThatIsOffNeverTraps() throws Fault {
        state.setSupervisor(false);
        for (int i = 0; i < 8; i++) {
            step();
        }
        assertEquals(8, state.getPC().value());
        assertFalse(state.isSupervisor());
    }

    @Test
    public void aHandlerThatDoesNotClearTheRequestIsInterruptedAgainAfterSRET() throws Fault {
        startTimer(1);
        state.setSupervisor(false);
        step();
        step(); // traps, then runs SRET
        assertFalse(state.isSupervisor());
        assertEquals(1, state.getPC().value()); // back at the interrupted instruction
        var op = machine.fetch(state);
        assertEquals("SRET", op.getMnemonic()); // the request is still up, so it traps again
        assertTrue(state.isSupervisor());
    }

    @Test
    public void reloadingTheTimerInTheHandlerClearsTheRequestAndSRETRestoresUserMode() throws Fault {
        startTimer(1);
        state.setSupervisor(false);
        step();
        var op = machine.fetch(state); // trap, and fetch the handler's SRET
        assertEquals("SRET", op.getMnemonic());
        assertTrue(state.isSupervisor());
        startTimer(0); // what a handler does: any write clears the request
        op.execute(state);
        assertFalse(state.isSupervisor()); // SRET restored the interrupted flags
        assertEquals(1, state.getPC().value());
        var next = machine.fetch(state);
        assertEquals("NOP", next.getMnemonic());
        assertEquals(2, state.getPC().value());
    }
}
