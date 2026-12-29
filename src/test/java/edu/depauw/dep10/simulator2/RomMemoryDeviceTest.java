package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.common.PlainMemoryDevice;
import edu.depauw.dep10.simulator2.common.RomMemoryDevice;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of the overlay that only simulates ROM: a section that can be executed
 * but not written is ROM in every mode, and nothing else is ever refused.
 */
public class RomMemoryDeviceTest {
    private RomMemoryDevice memory;

    @BeforeEach
    public void setUp() {
        memory = new RomMemoryDevice(new PlainMemoryDevice(0x10000));
        memory.protect(Word.of(0x1000), 0x100, new Permissions(true, false, true)); // rx
        memory.protect(Word.of(0x2000), 0x100, new Permissions(true, true, false)); // rw
        memory.protect(Word.of(0x3000), 0x100, new Permissions(true, false, false)); // r
        memory.protect(Word.of(0x4000), 0x100, Permissions.NONE);
        memory.protect(Word.of(0x5000), 0x100, new Permissions(true, true, true)); // rwx
    }

    private static Word w(int address) {
        return Word.of(address);
    }

    @Test
    public void anRxSectionIsRomThatCanBeLoadedReadAndFetched() throws Fault {
        memory.loadB(w(0x1000), UByte.of(0x42));
        assertTrue(memory.isRom(w(0x1000)));
        assertEquals(0x42, memory.readB(w(0x1000)).value());
        assertEquals(0x42, memory.fetchB(w(0x1000)).value());
        assertFalse(memory.canWriteB(w(0x1000)));
        assertThrows(Fault.class, () -> memory.writeB(w(0x1000), UByte.of(1)));
        assertEquals(0x42, memory.readB(w(0x1000)).value());
    }

    @Test
    public void aWordWriteIntoRomFaultsAndWritesNothing() {
        assertThrows(Fault.class, () -> memory.writeW(w(0x10FF), Word.of(0x1234)));
        assertEquals(0, memory.peekB(w(0x10FF)).value());
        assertEquals(0, memory.peekB(w(0x1100)).value());
    }

    @Test
    public void anythingThatIsNotRxIsRam() throws Fault {
        // rw, r, no access and rwx are all ordinary memory here: the MMU decides what user mode may do
        for (int page : new int[] { 0x20, 0x30, 0x40, 0x50 }) {
            var address = w(page * 256);
            assertFalse(memory.isRom(address));
            memory.writeB(address, UByte.of(7));
            assertEquals(7, memory.readB(address).value());
            assertEquals(7, memory.fetchB(address).value());
        }
    }

    @Test
    public void unprotectedAddressesAreRam() throws Fault {
        memory.writeB(w(0x0100), UByte.of(5));
        assertEquals(5, memory.readB(w(0x0100)).value());
    }

    @Test
    public void rangeThatDoesNotFitIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> memory.protect(w(0xFFF0), 0x20, new Permissions(true, false, true)));
    }

    @Test
    public void theDep10MachineLoadsItsOsAsRom() throws Fault {
        var image = new Pep10Image();
        image.addString("[0100 rx] 11 22 33 [0200 rw] 44 55 [0300] 66 [FFFB rw] FB 8F");
        var state = new Dep10Machine().init(memory -> image.loadInto(memory));
        assertEquals(0x11, state.readB(w(0x0100)).value());
        assertThrows(Fault.class, () -> state.writeB(w(0x0100), UByte.of(1)));
        state.writeB(w(0x0200), UByte.of(1)); // rw
        state.writeB(w(0x0300), UByte.of(1)); // no flags
        state.setSupervisor(false);
        assertThrows(Fault.class, () -> state.writeB(w(0x0100), UByte.of(1))); // ROM in every mode
        state.writeB(w(0x0200), UByte.of(2)); // and with the MMU off, user mode may do the rest
    }
}
