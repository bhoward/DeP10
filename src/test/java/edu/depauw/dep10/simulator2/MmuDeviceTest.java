package edu.depauw.dep10.simulator2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.common.PlainMemoryDevice;
import edu.depauw.dep10.simulator2.dep10.MmuDevice;
import edu.depauw.dep10.simulator2.dep10.MmuFault;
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
        mmu.writeB(BASE.plus(MmuDevice.MODE), UByte.of(MmuDevice.PROTECT));
    }

    private void setTranslatingTable(int value) throws Fault {
        mmu.writeW(BASE, Word.of(value));
        mmu.writeB(BASE.plus(MmuDevice.MODE), UByte.of(MmuDevice.TRANSLATE));
    }

    @Test
    public void startsOffAndChangesNothing() {
        assertFalse(mmu.isEnabled());
        assertFalse(mmu.isTranslating());
        assertEquals(0x1234, mmu.translate(Word.of(0x1234)).value());
    }

    @Test
    public void registersReadBackWhatWasWritten() throws Fault {
        setTable(0x4001); // an odd address is only an address now
        assertEquals(0x4001, mmu.readW(BASE).value());
        assertEquals(MmuDevice.PROTECT, mmu.readB(BASE.plus(MmuDevice.MODE)).value());
        assertTrue(mmu.isEnabled());
        assertFalse(mmu.isTranslating());
    }

    @Test
    public void modeMustBeZeroOneOrTwo() {
        assertThrows(Fault.class, () -> mmu.writeB(BASE.plus(MmuDevice.MODE), UByte.of(3)));
        assertFalse(mmu.isEnabled());
    }

    @Test
    public void faultRegistersAreReadOnly() throws Fault {
        mmu.setFault(new MmuFault(Word.of(0x0500), MmuFault.Kind.WRITE));
        assertEquals(0x0500, mmu.readW(BASE.plus(MmuDevice.FAULT_ADDRESS)).value());
        assertEquals(2, mmu.readB(BASE.plus(MmuDevice.FAULT_KIND)).value());
        assertFalse(mmu.canWriteB(BASE.plus(MmuDevice.FAULT_ADDRESS)));
        assertFalse(mmu.canWriteB(BASE.plus(MmuDevice.FAULT_KIND)));
        assertThrows(Fault.class, () -> mmu.writeB(BASE.plus(MmuDevice.FAULT_ADDRESS), UByte.of(1)));
        assertThrows(Fault.class, () -> mmu.writeB(BASE.plus(MmuDevice.FAULT_KIND), UByte.of(1)));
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
    public void translationModeUsesAPageTable() throws Fault {
        // Page table at 0x4000
        poke(0x4000 + 2 * 0x04, 0x20); // virtual page 4 -> frame 0x20
        poke(0x4000 + 2 * 0x04 + 1, 0b11); // rw
        setTranslatingTable(0x4000);
        assertTrue(mmu.isTranslating());
        assertEquals(0x2012, mmu.translate(Word.of(0x0412)).value());
        assertEquals(3, mmu.protectionBits(4));
        assertTrue(mmu.canUserWrite(Word.of(0x0412)));
    }

    @Test
    public void pageNotPresentHasNoAccess() throws Fault {
        poke(0x4000 + 2 * 0x05, 0x21);
        poke(0x4000 + 2 * 0x05 + 1, 0b00); // 00 means not present
        setTranslatingTable(0x4000);
        assertFalse(mmu.canUserRead(Word.of(0x0500)));
        assertFalse(mmu.canUserWrite(Word.of(0x0500)));
        assertFalse(mmu.canUserFetch(Word.of(0x0500)));
    }

    @Test
    public void codePageInAPageTableCanBeFetched() throws Fault {
        poke(0x4000 + 2 * 0x01, 0x30);
        poke(0x4000 + 2 * 0x01 + 1, 0b01); // rx
        setTranslatingTable(0x4000);
        assertTrue(mmu.canUserFetch(Word.of(0x0100)));
        assertEquals(0x3000, mmu.translate(Word.of(0x0100)).value());
        assertFalse(mmu.canUserWrite(Word.of(0x0100)));
    }

    @Test
    public void writingOneByteAtATimeBuildsTheRegister() throws Fault {
        mmu.writeB(BASE, UByte.of(0x40));
        mmu.writeB(BASE.plus(1), UByte.of(0x02));
        assertEquals(0x4002, mmu.getTable().value());
    }

    // The memory that user mode sees

    private void openAllPagesReadWrite() {
        for (int i = 0; i < 64; i++) {
            poke(0x4000 + i, 0xFF);
        }
    }

    @Test
    public void userMemoryIsPlainWhenTheMmuIsOff() throws Fault {
        var user = mmu.userMemory();
        user.writeB(Word.of(0xFF30), UByte.of(7)); // not even the device page is closed
        assertEquals(7, memory.readB(Word.of(0xFF30)).value());
        assertEquals(7, user.readB(Word.of(0xFF30)).value());
    }

    @Test
    public void userMemoryRefusesWhatTheProtectionTableRefuses() throws Fault {
        poke(0x4000, 0b01_11_10_00); // pages 0 to 3: rx, rw, r, none
        setTable(0x4000);
        var user = mmu.userMemory();

        user.fetchB(Word.of(0x0010));
        user.readB(Word.of(0x0110));
        user.writeB(Word.of(0x0110), UByte.of(5));
        assertEquals(5, memory.readB(Word.of(0x0110)).value());

        var write = assertThrows(MmuFault.class, () -> user.writeB(Word.of(0x0010), UByte.of(1)));
        assertEquals(MmuFault.Kind.WRITE, write.getKind());
        assertEquals(0x0010, write.getAddress().value());
        assertEquals(MmuFault.Kind.FETCH,
                assertThrows(MmuFault.class, () -> user.fetchB(Word.of(0x0110))).getKind());
        assertEquals(MmuFault.Kind.READ,
                assertThrows(MmuFault.class, () -> user.readB(Word.of(0x0310))).getKind());
        assertEquals(MmuFault.Kind.WRITE,
                assertThrows(MmuFault.class, () -> user.writeB(Word.of(0x0210), UByte.of(1))).getKind());
    }

    @Test
    public void userMemoryNeverReachesTheDevicePage() throws Fault {
        openAllPagesReadWrite();
        setTable(0x4000);
        var user = mmu.userMemory();
        assertThrows(MmuFault.class, () -> user.readB(Word.of(0xFF20)));
        assertThrows(MmuFault.class, () -> user.writeB(Word.of(0xFF20), UByte.of(1)));
        assertFalse(user.canReadB(Word.of(0xFF20)));
        assertTrue(user.canReadB(Word.of(0xFE20)));
    }

    @Test
    public void translationSendsUserAddressesToFrames() throws Fault {
        poke(0x4000 + 2 * 0x04, 0x20); // virtual page 4 -> frame 0x20, rw
        poke(0x4000 + 2 * 0x04 + 1, 0b11);
        poke(0x2012, 0x99);
        setTranslatingTable(0x4000);
        var user = mmu.userMemory();

        assertEquals(0x99, user.readB(Word.of(0x0412)).value());
        user.writeB(Word.of(0x0413), UByte.of(0x42));
        assertEquals(0x42, memory.readB(Word.of(0x2013)).value());
        assertEquals(0x99, user.peekB(Word.of(0x0412)).value());
        // Virtual page 5 is not present, so even its offset 0 is refused
        assertThrows(MmuFault.class, () -> user.readB(Word.of(0x0500)));
    }

    @Test
    public void aFrameInTheDevicePageIsRefused() throws Fault {
        poke(0x4000 + 2 * 0x04, 0xFF); // virtual page 4 -> frame 0xFF
        poke(0x4000 + 2 * 0x04 + 1, 0b11);
        setTranslatingTable(0x4000);
        assertThrows(MmuFault.class, () -> mmu.userMemory().readB(Word.of(0x0410)));
    }

    @Test
    public void supervisorMemoryIsNotAffected() throws Fault {
        openAllPagesReadWrite();
        poke(0x4000 + 0x10, 0x00); // pages 0x40 to 0x43: none
        setTable(0x4000);
        // The physical memory the machine uses in supervisor mode has no checks
        memory.writeB(Word.of(0x4000 + 0x10), UByte.of(1));
        assertEquals(1, memory.readB(Word.of(0x4010)).value());
        assertThrows(MmuFault.class, () -> mmu.userMemory().readB(Word.of(0x4000)));
    }
}
