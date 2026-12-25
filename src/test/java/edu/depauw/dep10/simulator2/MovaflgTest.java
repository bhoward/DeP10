package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * MOVAFLG loads the flags from A but must never change the P flag, so a user
 * program cannot make itself a supervisor. The program is MOVAFLG, MOVFLGA, NOP.
 */
public class MovaflgTest {
    private final Dep10Machine machine = new Dep10Machine();

    private Dep10State boot() {
        var image = new Pep10Image();
        image.addString("04 03 07 [FFF9] 00 00");
        return machine.init(memory -> {
            for (int i = 0; i < memory.size(); i++) {
                memory.loadB(Word.of(i), UByte.of(0));
            }
            image.loadInto(memory);
        });
    }

    private Operation step(Dep10State state) throws Fault {
        var op = machine.fetch(state);
        op.execute(state);
        return op;
    }

    @Test
    public void userModeCannotSetP() throws Fault {
        var state = boot();
        state.setSupervisor(false);
        state.setA(Word.of(0x00FF));
        var op = step(state);
        assertEquals("MOVAFLG", op.getMnemonic());
        assertFalse(state.isSupervisor());
        assertEquals(0x7F, state.getFlags().value());
    }

    @Test
    public void supervisorModeCannotClearP() throws Fault {
        var state = boot();
        assertTrue(state.isSupervisor());
        state.setA(Word.of(0x0000));
        step(state);
        assertTrue(state.isSupervisor());
        assertEquals(0x80, state.getFlags().value());
    }

    @Test
    public void conditionFlagsStillLoadInBothModes() throws Fault {
        var user = boot();
        user.setSupervisor(false);
        user.setA(Word.of(0x000A));
        step(user);
        assertEquals(0x0A, user.getFlags().value());

        var sys = boot();
        sys.setA(Word.of(0x0005));
        step(sys);
        assertEquals(0x85, sys.getFlags().value());
    }

    @Test
    public void movflgaStillReadsTheWholeFlagsByte() throws Fault {
        var state = boot();
        state.setA(Word.of(0x0003));
        step(state); // MOVAFLG
        step(state); // MOVFLGA
        assertEquals(0x83, state.getA().value());
    }
}
