package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.simulator2.pep10.UnimplementedInstruction;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of the 13-byte trap frame: what SCALL and an unimplemented instruction
 * save, where the handler starts, and that SRET puts everything back.
 *
 * The program at 0x0000 is SCALL 5,i then two NOPs; the trap handler is a lone
 * SRET at 0x0100. The initial SP is 0xFB8F, so the frame starts at 0xFB82:
 * flags +0, A +1, X +3, PC +5, SP +7, IR1 +9, operand +11.
 */
public class TrapFrameTest {
    private static final int FRAME = 0xFB82;
    private static final int INITIAL_SP_VECTOR = 0xFFFB;
    private static final String PROGRAM = "38 00 05 07 07 [0100] 02 [FFF7] 01 00 [FFF9] 00 00 FB 8F";
    private static final String BAD_PROGRAM = "09 7F 02 [0100] 02 [FFF7] 01 00 [FFF9] 00 00 FB 8F";

    private final Dep10Machine machine = new Dep10Machine();
    private Dep10State state;

    private Dep10State boot(String program) {
        var image = new Pep10Image();
        image.addString(program);
        return machine.init(memory -> {
            for (int i = 0; i < memory.size(); i++) {
                memory.loadB(Word.of(i), UByte.of(0));
            }
            image.loadInto(memory);
        });
    }

    @BeforeEach
    public void setUp() {
        state = boot(PROGRAM);
    }

    private Operation step() throws Fault {
        var op = machine.fetch(state);
        op.execute(state);
        return op;
    }

    private int frameW(int offset) throws Fault {
        return state.readW(Word.of(FRAME + offset)).value();
    }

    @Test
    public void scallSavesEveryRegisterInTheFrame() throws Fault {
        state.setA(Word.of(0x1234));
        state.setX(Word.of(0x5678));
        state.setSupervisor(false);
        state.setFlags(UByte.of(0x05)); // N and C, with P clear
        var op = step();
        assertEquals("SCALL", op.getMnemonic());
        assertEquals(0x05, state.readB(Word.of(FRAME)).value());
        assertEquals(0x1234, frameW(1));
        assertEquals(0x5678, frameW(3));
        assertEquals(3, frameW(5)); // PC after the three-byte SCALL
        assertEquals(0xFB8F, frameW(7)); // SP before the trap
    }

    @Test
    public void scallStartsTheHandlerInSupervisorModeOnTheFrame() throws Fault {
        state.setSupervisor(false);
        step();
        assertEquals(0x0100, state.getPC().value());
        assertEquals(FRAME, state.getSP().value());
        assertTrue(state.isSupervisor());
    }

    @Test
    public void scallRecordsTheOperandInTheFrame() throws Fault {
        step();
        assertEquals(5, frameW(11));
    }

    @Test
    public void sretRestoresRegistersFlagsAndMode() throws Fault {
        state.setA(Word.of(0x1234));
        state.setX(Word.of(0x5678));
        state.setSupervisor(false);
        state.setFlags(UByte.of(0x05));
        step(); // SCALL
        state.setA(Word.of(0));
        state.setX(Word.of(0));
        var op = step(); // the handler's SRET
        assertEquals("SRET", op.getMnemonic());
        assertEquals(0x1234, state.getA().value());
        assertEquals(0x5678, state.getX().value());
        assertEquals(3, state.getPC().value());
        assertEquals(0xFB8F, state.getSP().value());
        assertEquals(0x05, state.getFlags().value());
        assertFalse(state.isSupervisor());
    }

    @Test
    public void sretFromASupervisorCallStaysInSupervisorMode() throws Fault {
        step(); // the machine boots in supervisor mode
        step();
        assertTrue(state.isSupervisor());
        assertEquals(3, state.getPC().value());
    }

    @Test
    public void aTrapAndSretLeaveTheInitialStackPointerAlone() throws Fault {
        step();
        step();
        assertEquals(0xFB8F, state.readW(Word.of(INITIAL_SP_VECTOR)).value());
    }

    @Test
    public void anUnimplementedInstructionTrapsThroughHandle() throws Fault {
        state = boot(BAD_PROGRAM);
        state.setSupervisor(false);
        var fault = assertThrows(UnimplementedInstruction.class, () -> step());
        machine.handle(fault, state);
        assertEquals(0x0100, state.getPC().value());
        assertTrue(state.isSupervisor());
        assertEquals(0x097F, frameW(9)); // IR1: the prefix and the bad second byte
        assertEquals(0x00, state.readB(Word.of(FRAME)).value()); // user mode when it faulted
    }

    @Test
    public void sretAfterAnUnimplementedInstructionResumesAfterIt() throws Fault {
        state = boot(BAD_PROGRAM);
        state.setSupervisor(false);
        var fault = assertThrows(UnimplementedInstruction.class, () -> step());
        machine.handle(fault, state);
        step(); // SRET
        assertFalse(state.isSupervisor());
        assertEquals(2, state.getPC().value()); // after the two-byte instruction
    }
    
    @Test
    public void sretInUserModeIsUnimplemented() throws Fault {
        state = boot(BAD_PROGRAM);
        state.setSupervisor(false);
        var fault = assertThrows(UnimplementedInstruction.class, () -> step());
        machine.handle(fault, state);
        step(); // SRET
        var fault2 = assertThrows(UnimplementedInstruction.class, () -> step());
        machine.handle(fault2, state);
        assertEquals(0x0100, state.getPC().value());
        assertTrue(state.isSupervisor());
        assertEquals(0x0002, frameW(9)); // IR1: the user mode SRET instruction
        assertEquals(0x00, state.readB(Word.of(FRAME)).value()); // user mode when it faulted
    }
}
