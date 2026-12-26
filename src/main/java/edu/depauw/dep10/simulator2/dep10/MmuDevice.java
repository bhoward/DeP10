package edu.depauw.dep10.simulator2.dep10;

import edu.depauw.dep10.simulator2.Action;
import edu.depauw.dep10.simulator2.DebugState;
import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.common.BaseState;
import edu.depauw.dep10.simulator2.common.Device;
import edu.depauw.dep10.simulator2.common.MemoryDevice;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * The memory management unit of the fancy machine: the registers and the table
 * lookup. It says what user mode may do with a page, and where a virtual address
 * lands in physical memory. It does not know which mode the processor is in, and
 * it does not stop any access; the machine asks it and decides.
 * <p>
 * Layout, as byte offsets from the base address:
 * <ul>
 * <li>0 and 1: the table register, one word, read and write. Zero, the default,
 * turns the MMU off. An even value is the address of a protection table; an
 * odd value turns translation on, and its upper 15 bits are the address of a
 * page table.</li>
 * <li>2 and 3: the fault address, one word, read only. The machine sets it when a
 * user-mode access is refused.</li>
 * </ul>
 * Pages are 256 bytes, so the high byte of an address is its page number.
 * <p>
 * A protection table has two bits per page, four pages to a byte, with page 0 in
 * the top two bits of the first byte. A page table has one word per page: the
 * high byte is the physical frame number and the low two bits are the same
 * protection bits. The protection bits are 0 (00) no access, 2 (10) read only, 3
 * (11) read and write, and 1 (01) read and execute. Page 0xFF holds the devices
 * and is never open to user mode.
 */
public class MmuDevice implements Device {
    public static final int SIZE = 4;
    public static final int TABLE = 0;
    public static final int FAULT_ADDRESS = 2;

    /** The page that holds the I/O devices and the MMU registers. */
    public static final int DEVICE_PAGE = 0xFF;

    private final Word base;
    private final MemoryDevice memory;
    private Word table = Word.of(0);
    private Word faultAddress = Word.of(0);

    /**
     * Construct an MMU to be mounted at the given base address. It reads its tables
     * from the given physical memory, without permission checks or side effects.
     * 
     * @param baseAddress
     * @param physicalMemory
     */
    public MmuDevice(Word baseAddress, MemoryDevice physicalMemory) {
        this.base = baseAddress;
        this.memory = physicalMemory;
    }

    private int offset(Word address) {
        return (address.value() - base.value()) & 0xFFFF;
    }

    /** @return true if the table register is not zero, so user mode is checked */
    public boolean isEnabled() {
        return table.value() != 0;
    }

    /** @return true if the table register is odd, so addresses are translated */
    public boolean isTranslating() {
        return isEnabled() && (table.value() & 1) != 0;
    }

    /** @return the table register */
    public Word getTable() {
        return table;
    }

    /** @return the virtual address of the last refused access */
    public Word getFaultAddress() {
        return faultAddress;
    }

    /**
     * Record the address of a refused access, for the operating system to read.
     * 
     * @param address
     */
    public void setFaultAddress(Word address) {
        faultAddress = address;
    }

    /**
     * @param page a page number, 0 to 255
     * @return the two protection bits of the page
     */
    public int protectionBits(int page) {
        int t = table.value();
        if ((t & 1) != 0) {
            // The low byte of the page's word holds the bits
            return memory.peekB(Word.of(((t & 0xFFFE) + 2 * page + 1) & 0xFFFF)).value() & 3;
        }
        int entry = memory.peekB(Word.of((t + page / 4) & 0xFFFF)).value();
        return (entry >> (6 - 2 * (page % 4))) & 3;
    }

    /**
     * @param address a virtual address
     * @return true if user mode may read the byte
     */
    public boolean canUserRead(Word address) {
        int page = address.value() >> 8;
        return page != DEVICE_PAGE && protectionBits(page) != 0;
    }

    /**
     * @param address a virtual address
     * @return true if user mode may write the byte
     */
    public boolean canUserWrite(Word address) {
        int page = address.value() >> 8;
        return page != DEVICE_PAGE && protectionBits(page) == 3;
    }

    /**
     * @param address a virtual address
     * @return true if user mode may execute the byte
     */
    public boolean canUserFetch(Word address) {
        int page = address.value() >> 8;
        return page != DEVICE_PAGE && protectionBits(page) == 1;
    }

    /**
     * @param address a virtual address
     * @return the physical address: the same one when translation is off, and
     *         otherwise the page's frame number followed by the offset
     */
    public Word translate(Word address) {
        if (!isTranslating()) {
            return address;
        }
        int entry = memory.peekB(Word.of(((table.value() & 0xFFFE) + 2 * (address.value() >> 8)) & 0xFFFF)).value();
        return Word.of((entry << 8) | (address.value() & 0xFF));
    }

    @Override
    public void tick(BaseState state) {
        // Nothing counts
    }

    @Override
    public boolean canFetchB(Word address) {
        return false;
    }

    @Override
    public boolean canReadB(Word address) {
        return offset(address) < SIZE;
    }

    @Override
    public boolean canWriteB(Word address) {
        return offset(address) < FAULT_ADDRESS;
    }

    @Override
    public UByte fetchB(Word address) throws Fault {
        throw new Fault("Cannot execute from the MMU");
    }

    @Override
    public UByte readB(Word address) throws Fault {
        return switch (offset(address)) {
        case TABLE -> table.hi();
        case TABLE + 1 -> table.lo();
        case FAULT_ADDRESS -> faultAddress.hi();
        case FAULT_ADDRESS + 1 -> faultAddress.lo();
        default -> throw new Fault("Nothing to read in the MMU at offset " + offset(address));
        };
    }

    @Override
    public void writeB(Word address, UByte value) throws Fault {
        switch (offset(address)) {
        case TABLE -> table = value.with(table.lo());
        case TABLE + 1 -> table = table.hi().with(value);
        default -> throw new Fault("Cannot write to the MMU at offset " + offset(address));
        }
    }

    private record SetTable(MmuDevice mmu, Word oldTable, Word newTable) implements Action {
        @Override
        public void undo(DebugState state) {
            mmu.table = oldTable;
        }

        @Override
        public String getTrace() {
            return "mmu table: %04X->%04X".formatted(oldTable.value(), newTable.value());
        }
    }

    @Override
    public void writeB(Word address, UByte value, DebugState state) throws Fault {
        var old = table;
        writeB(address, value);
        state.record(new SetTable(this, old, table));
    }
}
