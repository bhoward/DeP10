package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.dep10.MmuDevice;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Address translation on the whole machine: the page table is a table of
 * words at 0x4000 (frame in the high byte, protection in the low two bits),
 * and the user program lives in physical frame 0x20 so that it runs at virtual
 * address 0. The trap handler is a lone SRET at 0x0100 and the trap frame
 * starts at 0xFB82.
 * <p>
 * Virtual page 0 is rx (frame 0x20), page 4 is rw (frame 0x10) and page 5 is
 * read only (frame 0x11); every other page is not present.
 */
public class MmuTranslationTest {
    private static final int FRAME = 0xFB82;
    private static final Word MMU = Dep10Machine.MMU;
    private static final int CODE = 1, READ = 2, READ_WRITE = 3;
    private static final String VECTORS = "[0100] 02 [FFF7] 01 00 [FFF9] 00 00 FB 8F";

    private final Dep10Machine machine = new Dep10Machine();
    private Dep10State state;

    private void map(int table, int page, int frame, int bits) throws Fault {
        state.writeW(Word.of(table + 2 * page), Word.of(frame << 8 | bits));
    }

    private void start(String program) throws Fault {
        var image = new Pep10Image();
        image.addString("[2000] " + program + " " + VECTORS);
        state = machine.init(memory -> {
            for (int i = 0; i < memory.size(); i++) {
                memory.loadB(Word.of(i), UByte.of(0));
            }
            image.loadInto(memory);
        });
        map(0x4000, 0, 0x20, CODE);
        map(0x4000, 4, 0x10, READ_WRITE);
        map(0x4000, 5, 0x11, READ);
        state.writeW(MMU, Word.of(0x4000));
        state.writeB(MMU.plus(MmuDevice.MODE), UByte.of(MmuDevice.TRANSLATE));
        state.setSupervisor(false);
    }

    private void step() {
        try {
            state.perform(machine.fetch(state));
            state.tick();
        } catch (Fault fault) {
            machine.handle(fault, state);
        }
    }

    private int at(int address) throws Fault {
        return state.readW(Word.of(address)).value();
    }

    private int mmu(int register) throws Fault {
        return state.readB(MMU.plus(register)).value();
    }

    @Test
    public void aUserStoreLandsInTheMappedFrameAndReadsSeeIt() throws Fault {
        // LDWA 0x1234,i; STWA 0x0400,d; LDWA 0,i; LDWA 0x0400,d
        start("C0 12 34 E1 04 00 C0 00 00 C1 04 00");
        for (int i = 0; i < 4; i++) {
            step();
        }
        assertTrue(!state.isSupervisor());
        assertEquals(0x1234, state.getA().value()); // read back through the same mapping
        state.setSupervisor(true);
        assertEquals(0x1234, at(0x1000)); // physical frame 0x10
        assertEquals(0, at(0x0400)); // the page with the same number is untouched
    }

    @Test
    public void aByteStoreIntoAReadOnlyPageTrapsWithTheVirtualAddress() throws Fault {
        // LDWA 0x1234,i; STBA 0x04FF,d; STBA 0x0500,d
        start("C0 12 34 F1 04 FF F1 05 00");
        step();
        step();
        step(); // refused
        assertTrue(state.isSupervisor());
        assertEquals(0x34, state.readB(Word.of(0x10FF)).value()); // the first store stays
        assertEquals(0, state.readB(Word.of(0x1100)).value());
        assertEquals(0x0500, at(MMU.value() + MmuDevice.FAULT_ADDRESS)); // virtual, not 0x1100
        assertEquals(2, mmu(MmuDevice.FAULT_KIND));
        assertEquals(6, at(FRAME + 5)); // retry the second STBA
    }

    @Test
    public void aPageThatIsNotPresentTraps() throws Fault {
        // LDWA 0x0600,d
        start("C1 06 00");
        step();
        assertTrue(state.isSupervisor());
        assertEquals(0x0600, at(MMU.value() + MmuDevice.FAULT_ADDRESS));
        assertEquals(1, mmu(MmuDevice.FAULT_KIND));
        assertEquals(MMU.value(), at(FRAME + 11)); // the operand says it was the MMU
    }

    @Test
    public void aWordStoreWhoseSecondByteIsRefusedWritesNeitherByte() throws Fault {
        // LDWA 0x1234,i; STWA 0x04FF,d: the low byte falls in the read-only page 5
        start("C0 12 34 E1 04 FF");
        step();
        step();
        assertTrue(state.isSupervisor());
        assertEquals(0, state.readB(Word.of(0x10FF)).value()); // the high byte was taken back
        assertEquals(0x0500, at(MMU.value() + MmuDevice.FAULT_ADDRESS));
    }

    @Test
    public void twoPageTablesGiveTwoAddressSpaces() throws Fault {
        // LDWA 0x4321,i; STWA 0x0400,d, run once under each table
        start("C0 43 21 E1 04 00");
        state.setSupervisor(true);
        map(0x4400, 0, 0x20, CODE);
        map(0x4400, 4, 0x12, READ_WRITE);
        state.setSupervisor(false);
        step();
        step();
        state.setSupervisor(true);
        assertEquals(0x4321, at(0x1000)); // first address space
        assertEquals(0, at(0x1200));
        state.writeW(MMU, Word.of(0x4400)); // what an OS does on a context switch
        state.setPC(Word.of(0));
        state.setSupervisor(false);
        step();
        step();
        state.setSupervisor(true);
        assertEquals(0x4321, at(0x1200)); // second address space, same virtual address
    }

    @Test
    public void userModeCannotChangeTheTableRegister() throws Fault {
        // LDWA 0,i; STWA 0xFF20,d
        start("C0 00 00 E1 FF 20");
        step();
        step();
        assertTrue(state.isSupervisor());
        assertEquals(0xFF20, at(MMU.value() + MmuDevice.FAULT_ADDRESS));
        assertEquals(0x4000, at(MMU.value())); // unchanged
    }

    @Test
    public void theTimerStillFiresAndTheSavedPcIsVirtual() throws Fault {
        // Three NOPs, then more of them; the timer runs out after three cycles
        start("07 07 07 07 07 07");
        state.setSupervisor(true);
        state.writeW(Dep10Machine.TIMER, Word.of(3));
        state.setSupervisor(false);
        step();
        step();
        step();
        machine.fetch(state); // the timer has run out: the interrupt is taken here
        assertTrue(state.isSupervisor());
        assertEquals(3, at(FRAME + 5)); // virtual address 3, not 0x2003
    }
}
