package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.dep10.MmuDevice;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of what happens when the MMU refuses a user access: the instruction is
 * taken back, the MMU's fault registers say what was refused, and the machine
 * traps with IR1 = 0 and the operand the MMU's base address. The trap handler
 * is a lone SRET at 0x0100, the initial SP is 0xFB8F, and so the trap frame
 * starts at 0xFB82.
 * <p>
 * Pages for these tests: page 0 is rx, page 1 is rw, and every other page has no
 * user access.
 */
public class MmuTrapTest {
    private static final int FRAME = 0xFB82;
    private static final Word MMU = Dep10Machine.MMU;
    private static final String VECTORS = "[0100] 02 [FFF7] 01 00 [FFF9] 00 00 FB 8F";

    private final Dep10Machine machine = new Dep10Machine();
    private Dep10State state;

    private void start(String program) throws Fault {
        var image = new Pep10Image();
        image.addString(program + " " + VECTORS);
        state = machine.init(memory -> {
            for (int i = 0; i < memory.size(); i++) {
                memory.loadB(Word.of(i), UByte.of(0));
            }
            image.loadInto(memory);
        });
        state.writeB(Word.of(0x4000), UByte.of(0b01_11_00_00));
        state.writeW(MMU, Word.of(0x4000));
        state.writeB(MMU.plus(MmuDevice.MODE), UByte.of(MmuDevice.PROTECT));
        state.setSupervisor(false);
    }

    /** One cycle of the controller: an instruction, or the handling of its fault. */
    private void step() {
        try {
            state.perform(machine.fetch(state));
            state.tick();
        } catch (Fault fault) {
            machine.handle(fault, state);
        }
    }

    @Test
    
    public void aRefusedWriteTraps() throws Fault {
        // LDWA 0x1234,i then STWA 0x0010,d: page 0 may not be written
        start("C0 12 34 E1 00 10");
        step();
        step();

        assertTrue(state.isSupervisor());
        assertEquals(0x0100, state.getPC().value()); // at the handler
        assertEquals(0, state.readB(Word.of(0x0010)).value()); // nothing was written
        assertEquals(0x1234, state.readW(Word.of(FRAME + 1)).value()); // A as it was
        assertEquals(3, state.readW(Word.of(FRAME + 5)).value()); // PC of the STWA, to retry
        assertEquals(0, state.readB(Word.of(FRAME)).value() & 0x80); // the frame says user mode
        assertEquals(0, state.readW(Word.of(FRAME + 9)).value()); // IR1 = 0
        assertEquals(MMU.value(), state.readW(Word.of(FRAME + 11)).value()); // the operand is the MMU
    }

    @Test
    public void theMmuSaysWhatWasRefused() throws Fault {
        start("C0 12 34 E1 00 10");
        step();
        step();
        assertEquals(0x0010, state.readW(MMU.plus(MmuDevice.FAULT_ADDRESS)).value());
        assertEquals(2, state.readB(MMU.plus(MmuDevice.FAULT_KIND)).value()); // 2 is a write
    }

    @Test
    public void aRefusedReadIsReportedAsARead() throws Fault {
        // LDWA 0x0300,d: page 3 has no access
        start("C1 03 00");
        step();
        assertEquals(0x0300, state.readW(MMU.plus(MmuDevice.FAULT_ADDRESS)).value());
        assertEquals(1, state.readB(MMU.plus(MmuDevice.FAULT_KIND)).value());
        assertEquals(0, state.readW(Word.of(FRAME + 5)).value()); // retry the LDWA
    }

    @Test
    public void aRefusedFetchIsReportedAsAFetch() throws Fault {
        // BR 0x0100: page 1 is rw, not executable, so the fetch there is refused
        start("24 01 00");
        step(); // the BR is fine
        step(); // the next fetch is refused
        assertEquals(0x0100, state.readW(MMU.plus(MmuDevice.FAULT_ADDRESS)).value());
        assertEquals(3, state.readB(MMU.plus(MmuDevice.FAULT_KIND)).value());
        assertEquals(0x0100, state.readW(Word.of(FRAME + 5)).value()); // PC of the refused fetch
    }

    @Test
    public void bytesWrittenBeforeTheFaultAreTakenBack() throws Fault {
        // LDWA 0x1234,i then STWA 0x01FF,d: the high byte lands in page 1, which may
        // be written, and the low byte in page 2, which may not
        state = null;
        start("C0 12 34 E1 01 FF");
        state.setSupervisor(true);
        state.writeB(Word.of(0x01FF), UByte.of(0x77));
        state.setSupervisor(false);
        step();
        step();
        assertEquals(0x77, state.readB(Word.of(0x01FF)).value()); // not left as 0x12
    }

    @Test
    public void registersChangedBeforeTheFaultAreTakenBack() throws Fault {
        // CALL 0x0100 with SP in a page that may not be written: CALL moves SP down
        // before it stores the return address, and the store is refused
        start("36 01 00");
        state.setSP(Word.of(0x0300));
        step();
        assertEquals(0x0300, state.readW(Word.of(FRAME + 7)).value()); // SP as it was
        assertEquals(0, state.readW(Word.of(FRAME + 5)).value()); // PC of the CALL
    }

    @Test
    public void theHandlerCanReturnAndRetry() throws Fault {
        start("C0 12 34 E1 00 10");
        step();
        step(); // fault, now at the handler
        step(); // SRET
        assertFalse(state.isSupervisor());
        assertEquals(3, state.getPC().value()); // back at the STWA
        assertEquals(0x1234, state.getA().value());
    }

    @Test
    public void aSystemCallStillWorksWithTheMmuOn() throws Fault {
        // SCALL writes its frame while in user mode; the frame must not go through the MMU
        start("38 00 00");
        step();
        assertTrue(state.isSupervisor());
        assertEquals(0x0100, state.getPC().value());
        assertEquals(3, state.readW(Word.of(FRAME + 5)).value());
    }

    @Test
    public void theDebugMachineTrapsToo() throws Fault {
        var image = new Pep10Image();
        image.addString("C0 12 34 E1 00 10 " + VECTORS);
        var debug = machine.initDebug(memory -> {
            for (int i = 0; i < memory.size(); i++) {
                memory.loadB(Word.of(i), UByte.of(0));
            }
            image.loadInto(memory);
        });
        debug.writeB(Word.of(0x4000), UByte.of(0b01_11_00_00));
        debug.writeW(MMU, Word.of(0x4000));
        debug.writeB(MMU.plus(MmuDevice.MODE), UByte.of(MmuDevice.PROTECT));
        debug.setSupervisor(false);
        for (int i = 0; i < 2; i++) {
            try {
                debug.perform(machine.fetch(debug));
                debug.tick();
            } catch (Fault fault) {
                machine.handle(fault, debug);
            }
        }
        assertTrue(debug.isSupervisor());
        assertEquals(0x0100, debug.getPC().value());
        assertEquals(0x0010, debug.readW(MMU.plus(MmuDevice.FAULT_ADDRESS)).value());
        assertEquals(3, debug.readW(Word.of(FRAME + 5)).value());
    }
}
