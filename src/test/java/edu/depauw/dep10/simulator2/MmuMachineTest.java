package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.dep10.MmuDevice;
import edu.depauw.dep10.simulator2.dep10.MmuFault;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of the MMU on the machine: supervisor mode goes straight to the
 * physical memory, and user mode goes through the MMU's view once its mode
 * register is not zero. A fault is only raised here; trapping to the operating
 * system is a later step. The program is a run of NOPs at 0x0000.
 */
public class MmuMachineTest {
    private static final Word MMU = Dep10Machine.MMU;
    private static final Word MODE = MMU.plus(MmuDevice.MODE);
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

    /** Protection table at 0x4000: page 0 rx, page 1 rw, everything else none. */
    private void protectPages() throws Fault {
        state.writeB(Word.of(0x4000), UByte.of(0b01_11_00_00));
        state.writeW(MMU, Word.of(0x4000));
        state.writeB(MODE, UByte.of(MmuDevice.PROTECT));
    }

    @Test
    public void theMmuIsMountedAndStartsOff() throws Fault {
        assertEquals(0, state.readW(MMU).value());
        assertEquals(MmuDevice.OFF, state.readB(MODE).value());
    }

    @Test
    public void withTheMmuOffUserModeReachesTheDevices() throws Fault {
        state.setSupervisor(false);
        assertEquals(0, state.readW(Dep10Machine.TIMER).value());
        step();
        assertEquals(1, state.getPC().value());
    }

    @Test
    public void userModeMayFetchFromAnRxPage() throws Fault {
        protectPages();
        state.setSupervisor(false);
        step();
        step();
        assertEquals(2, state.getPC().value());
    }

    @Test
    public void userModeMayNotWriteAnRxPage() throws Fault {
        protectPages();
        state.setSupervisor(false);
        var fault = assertThrows(MmuFault.class, () -> state.writeB(Word.of(0x0010), UByte.of(1)));
        assertEquals(MmuFault.Kind.WRITE, fault.getKind());
        assertEquals(0x0010, fault.getAddress().value());
    }

    @Test
    public void userModeMayReadAndWriteAnRwPage() throws Fault {
        protectPages();
        state.setSupervisor(false);
        state.writeW(Word.of(0x0120), Word.of(0x1234));
        assertEquals(0x1234, state.readW(Word.of(0x0120)).value());
    }

    @Test
    public void userModeMayNotFetchFromAnRwPage() throws Fault {
        protectPages();
        state.setSupervisor(false);
        state.setPC(Word.of(0x0120));
        var fault = assertThrows(MmuFault.class, () -> machine.fetch(state));
        assertEquals(MmuFault.Kind.FETCH, fault.getKind());
    }

    @Test
    public void userModeNeverReachesTheDevicesOnceTheMmuIsOn() throws Fault {
        protectPages();
        state.setSupervisor(false);
        assertThrows(MmuFault.class, () -> state.readW(Dep10Machine.TIMER));
        assertThrows(MmuFault.class, () -> state.readB(MODE));
    }

    @Test
    public void supervisorModeIsNotChecked() throws Fault {
        protectPages();
        state.writeW(Word.of(0x0010), Word.of(0x5678)); // rx page, but supervisor mode
        assertEquals(0x5678, state.readW(Word.of(0x0010)).value());
        assertEquals(0, state.readW(Dep10Machine.TIMER).value());
        assertEquals(MmuDevice.PROTECT, state.readB(MODE).value());
    }

    @Test
    public void translationSendsUserAccessesToTheFrame() throws Fault {
        // Page table at 0x4000: virtual page 0 -> frame 0x20, rx
        state.writeW(Word.of(0x4000), Word.of(0x2001));
        state.writeB(Word.of(0x2000), UByte.of(0x07)); // NOP in the frame
        state.writeB(Word.of(0x0000), UByte.of(0x55)); // something else at physical 0
        state.writeW(MMU, Word.of(0x4000));
        state.writeB(MODE, UByte.of(MmuDevice.TRANSLATE));
        state.setSupervisor(false);

        assertEquals(0x07, state.readB(Word.of(0x0000)).value()); // the frame, not 0x55
        step(); // runs the NOP from the frame
        assertEquals(1, state.getPC().value());
        state.setSupervisor(true);
        assertEquals(0x55, state.readB(Word.of(0x0000)).value()); // supervisor sees physical memory
    }

    @Test
    public void theDebugMachineUsesTheMmuToo() throws Fault {
        var image = new Pep10Image();
        image.addString(PROGRAM);
        var debug = machine.initDebug(memory -> image.loadInto(memory));
        debug.writeB(Word.of(0x4000), UByte.of(0b01_11_00_00));
        debug.writeW(MMU, Word.of(0x4000));
        debug.writeB(MODE, UByte.of(MmuDevice.PROTECT));
        debug.setSupervisor(false);
        assertThrows(MmuFault.class, () -> debug.writeB(Word.of(0x0010), UByte.of(1)));
        assertThrows(MmuFault.class, () -> debug.readW(Dep10Machine.TIMER));
    }
}
