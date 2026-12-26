package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.common.PlainMemoryDevice;
import edu.depauw.dep10.simulator2.dep10.MmuDevice;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * Tests of the MMU's registers and table lookup, on its own: a protection table
 * with two bits per page, a page table with a frame number per page, and the
 * rules that no table means no checking and that page 0xFF is never open.
 */
public class MmuDeviceTest {
    private static final Word BASE = Word.of(0xFF20);

    private PlainMemoryDevice memory;
    private MmuDevice mmu;

    @BeforeEach
    public void setUp() {
        memory = new PlainMemoryDevice(0x10000);
        mmu = new MmuDevice(BASE, memory);
    }

    private void poke(int address, int value) {
        memory.loadB(Word.of(address), UByte.of(value));
    }

    private void setTable(int value) throws Fault {
        mmu.writeW(BASE, Word.of(value));
    }

    @Test
    public void startsOffAndChangesNothing() {
        assertFalse(mmu.isEnabled());
        assertFalse(mmu.isTranslating());
        assertEquals(0x1234, mmu.translate(Word.of(0x1234)).value());
    }

    @Test
    public void tableRegisterReadsBackWhatWasWritten() throws Fault {
        setTable(0x4000);
        assertEquals(0x4000, mmu.readW(BASE).value());
        assertTrue(mmu.isEnabled());
        assertFalse(mmu.isTranslating());
    }

    @Test
    public void faultAddressIsReadOnly() throws Fault {
        mmu.setFaultAddress(Word.of(0x0500));
        assertEquals(0x0500, mmu.readW(BASE.plus(2)).value());
        assertFalse(mmu.canWriteB(BASE.plus(2)));
        assertThrows(Fault.class, () -> mmu.writeB(BASE.plus(2), UByte.of(1)));
    }

    @Test
    public void protectionTablePacksFourPagesToAByte() throws Fault {
        // Pages 0 to 3: 01 (rx), 11 (rw), 10 (r), 00 (none)
        poke(0x4000, 0b01_11_10_00);
        setTable(0x4000);
        assertEquals(1, mmu.protectionBits(0));
        assertEquals(3, mmu.protectionBits(1));
        assertEquals(2, mmu.protectionBits(2));
        assertEquals(0, mmu.protectionBits(3));
    }

    @Test
    public void protectionBitsDecideWhatUserModeMayDo() throws Fault {
        poke(0x4000, 0b01_11_10_00);
        setTable(0x4000);
        // rx page: read and execute, no write
        assertTrue(mmu.canUserRead(Word.of(0x0010)));
        assertTrue(mmu.canUserFetch(Word.of(0x0010)));
        assertFalse(mmu.canUserWrite(Word.of(0x0010)));
        // rw page: read and write, no execute
        assertTrue(mmu.canUserRead(Word.of(0x0110)));
        assertTrue(mmu.canUserWrite(Word.of(0x0110)));
        assertFalse(mmu.canUserFetch(Word.of(0x0110)));
        // r page
        assertTrue(mmu.canUserRead(Word.of(0x0210)));
        assertFalse(mmu.canUserWrite(Word.of(0x0210)));
        // no access
        assertFalse(mmu.canUserRead(Word.of(0x0310)));
        assertFalse(mmu.canUserWrite(Word.of(0x0310)));
        assertFalse(mmu.canUserFetch(Word.of(0x0310)));
    }

    @Test
    public void theDevicePageIsNeverOpenToUserMode() throws Fault {
        // Every page rw, but page 0xFF still refuses
        for (int i = 0; i < 64; i++) {
            poke(0x4000 + i, 0xFF);
        }
        setTable(0x4000);
        assertTrue(mmu.canUserWrite(Word.of(0xFE00)));
        assertFalse(mmu.canUserRead(Word.of(0xFF20)));
        assertFalse(mmu.canUserWrite(Word.of(0xFF20)));
        assertFalse(mmu.canUserFetch(Word.of(0xFF20)));
    }

    @Test
    public void oddTableRegisterTurnsOnTranslation() throws Fault {
        // Page table at 0x4000, written as 0x4001
        poke(0x4000 + 2 * 0x04, 0x20); // virtual page 4 -> frame 0x20
        poke(0x4000 + 2 * 0x04 + 1, 0b11); // rw
        setTable(0x4001);
        assertTrue(mmu.isTranslating());
        assertEquals(0x2012, mmu.translate(Word.of(0x0412)).value());
        assertEquals(3, mmu.protectionBits(4));
        assertTrue(mmu.canUserWrite(Word.of(0x0412)));
    }

    @Test
    public void pageNotPresentHasNoAccess() throws Fault {
        poke(0x4000 + 2 * 0x05, 0x21);
        poke(0x4000 + 2 * 0x05 + 1, 0b00); // 00 means not present
        setTable(0x4001);
        assertFalse(mmu.canUserRead(Word.of(0x0500)));
        assertFalse(mmu.canUserWrite(Word.of(0x0500)));
        assertFalse(mmu.canUserFetch(Word.of(0x0500)));
    }

    @Test
    public void codePageInAPageTableCanBeFetched() throws Fault {
        poke(0x4000 + 2 * 0x01, 0x30);
        poke(0x4000 + 2 * 0x01 + 1, 0b01); // rx
        setTable(0x4001);
        assertTrue(mmu.canUserFetch(Word.of(0x0100)));
        assertEquals(0x3000, mmu.translate(Word.of(0x0100)).value());
        assertFalse(mmu.canUserWrite(Word.of(0x0100)));
    }

    @Test
    public void writingOneByteAtATimeBuildsTheRegister() throws Fault {
        mmu.writeB(BASE, UByte.of(0x40));
        mmu.writeB(BASE.plus(1), UByte.of(0x01));
        assertEquals(0x4001, mmu.getTable().value());
    }
}
