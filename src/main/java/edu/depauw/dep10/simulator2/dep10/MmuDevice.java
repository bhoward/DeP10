package edu.depauw.dep10.simulator2.dep10;

import java.util.ArrayList;
import java.util.List;

import edu.depauw.dep10.simulator2.Action;
import edu.depauw.dep10.simulator2.DebugState;
import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.Permissions;
import edu.depauw.dep10.simulator2.common.BaseState;
import edu.depauw.dep10.simulator2.common.Device;
import edu.depauw.dep10.simulator2.common.MemoryDevice;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * The memory management unit of the fancy machine: its registers, the table
 * lookup, and the memory that user mode sees. In supervisor mode the machine goes
 * straight to the physical memory; in user mode it goes through
 * {@link #userMemory()}, which checks the page tables and translates addresses.
 * The MMU does not know which mode the processor is in, and it does not trap: a
 * refused access raises an {@link MmuFault}, and the machine decides what to do.
 * <p>
 * Layout, as byte offsets from the base address:
 * <ul>
 * <li>0 and 1: the table register, one word, read and write: the address of the
 * protection table or the page table.</li>
 * <li>2 and 3: the fault address, one word, read only: the virtual address of
 * the last refused access.</li>
 * <li>4: the mode register, one byte, read and write: 0 is off (user mode is not
 * checked), 1 is protection only, 2 is protection and translation.</li>
 * <li>5: the fault kind, one byte, read only: 0 for no fault yet, then 1 for a
 * read, 2 for a write and 3 for an instruction fetch.</li>
 * </ul>
 * Pages are 256 bytes, so the high byte of an address is its page number.
 * <p>
 * A protection table has two bits per page, four pages to a byte, with page 0 in
 * the top two bits of the first byte. A page table has one word per page: the
 * high byte is the physical frame number and the low two bits are the same
 * protection bits. The protection bits are 0 (00) no access, 2 (10) read only, 3
 * (11) read and write, and 1 (01) read and execute. Page 0xFF holds the devices
 * and is never open to user mode, either as a virtual page or as a frame.
 */
public class MmuDevice implements Device {
    public static final int SIZE = 6;
    public static final int TABLE = 0;
    public static final int FAULT_ADDRESS = 2;
    public static final int MODE = 4;
    public static final int FAULT_KIND = 5;

    /** Mode register values */
    public static final int OFF = 0;
    public static final int PROTECT = 1;
    public static final int TRANSLATE = 2;

    /** The page that holds the I/O devices and the MMU registers. */
    public static final int DEVICE_PAGE = 0xFF;

    private final Word base;
    private final MemoryDevice memory;
    private final UserMemory userMemory = new UserMemory();
    private Word table = Word.of(0);
    private Word faultAddress = Word.of(0);
    private int mode = OFF;
    private int faultKind = 0;
    private final List<int[]> writeLog = new ArrayList<>(); // physical address and old value of each user write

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

    /** @return true if the mode register is not zero, so user mode is checked */
    public boolean isEnabled() {
        return mode != OFF;
    }

    /** @return true if the mode register asks for translation */
    public boolean isTranslating() {
        return mode == TRANSLATE;
    }

    /** @return the mode register: 0, 1 or 2 */
    public int getMode() {
        return mode;
    }

    /** @return the table register */
    public Word getTable() {
        return table;
    }

    /** @return the virtual address of the last refused access */
    public Word getFaultAddress() {
        return faultAddress;
    }

    /** @return 0 if nothing has been refused, otherwise the code of the last {@link MmuFault.Kind} */
    public int getFaultKind() {
        return faultKind;
    }

    /**
     * Record a refused access, for the operating system to read.
     * 
     * @param fault
     */
    public void setFault(MmuFault fault) {
        faultAddress = fault.getAddress();
        faultKind = fault.getKind().code();
    }

    private record SetFault(MmuDevice mmu, Word oldAddress, int oldKind, Word newAddress, int newKind)
            implements Action {
        @Override
        public void undo(DebugState state) {
            mmu.faultAddress = oldAddress;
            mmu.faultKind = oldKind;
        }

        @Override
        public String getTrace() {
            return "mmu fault: %04X kind %d->%04X kind %d".formatted(oldAddress.value(), oldKind,
                    newAddress.value(), newKind);
        }
    }

    /**
     * Record a refused access, and tell the debugger how to take it back.
     * 
     * @param fault
     * @param state
     */
    public void setFault(MmuFault fault, DebugState state) {
        var oldAddress = faultAddress;
        var oldKind = faultKind;
        setFault(fault);
        state.record(new SetFault(this, oldAddress, oldKind, faultAddress, faultKind));
    }

    /** Forget the user-mode writes logged so far; the machine calls this before each user instruction. */
    public void clearWriteLog() {
        writeLog.clear();
    }

    /** Put back every byte that user mode has written since {@link #clearWriteLog()}, newest first. */
    public void undoWrites() {
        for (var entry : writeLog.reversed()) {
            memory.loadB(Word.of(entry[0]), UByte.of(entry[1]));
        }
        writeLog.clear();
    }

    private void logWrite(Word physical) {
        writeLog.add(new int[] { physical.value(), memory.peekB(physical).value() });
    }

    /**
     * @param page a page number, 0 to 255
     * @return the two protection bits of the page
     */
    public int protectionBits(int page) {
        int t = table.value();
        if (isTranslating()) {
            // The low byte of the page's word holds the bits
            return memory.peekB(Word.of((t + 2 * page + 1) & 0xFFFF)).value() & 3;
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
     * @return the physical address: the same one unless translation is on, and
     *         then the page's frame number followed by the offset
     */
    public Word translate(Word address) {
        if (!isTranslating()) {
            return address;
        }
        int entry = memory.peekB(Word.of((table.value() + 2 * (address.value() >> 8)) & 0xFFFF)).value();
        return Word.of((entry << 8) | (address.value() & 0xFF));
    }

    /**
     * @return the memory that user mode sees, built on the physical memory. With
     *         the MMU off it is the physical memory itself; otherwise every
     *         access is checked, and translated if the mode asks for that. A
     *         refused access raises an {@link MmuFault}.
     */
    public MemoryDevice userMemory() {
        return userMemory;
    }

    private class UserMemory implements MemoryDevice {
        private Word check(Word address, MmuFault.Kind kind) throws MmuFault {
            if (!isEnabled()) {
                return address;
            }
            boolean ok = switch (kind) {
            case READ -> canUserRead(address);
            case WRITE -> canUserWrite(address);
            case FETCH -> canUserFetch(address);
            };
            var physical = translate(address);
            if (!ok || (physical.value() >> 8) == DEVICE_PAGE) {
                throw new MmuFault(address, kind);
            }
            return physical;
        }

        private boolean allows(Word address, MmuFault.Kind kind) {
            try {
                check(address, kind);
                return true;
            } catch (MmuFault e) {
                return false;
            }
        }

        @Override
        public boolean canFetchB(Word address) {
            return allows(address, MmuFault.Kind.FETCH);
        }

        @Override
        public boolean canReadB(Word address) {
            return allows(address, MmuFault.Kind.READ);
        }

        @Override
        public boolean canWriteB(Word address) {
            return allows(address, MmuFault.Kind.WRITE);
        }

        @Override
        public UByte fetchB(Word address) throws Fault {
            return memory.fetchB(check(address, MmuFault.Kind.FETCH));
        }

        @Override
        public UByte readB(Word address) throws Fault {
            return memory.readB(check(address, MmuFault.Kind.READ));
        }

        @Override
        public void writeB(Word address, UByte value) throws Fault {
            var physical = check(address, MmuFault.Kind.WRITE);
            logWrite(physical);
            memory.writeB(physical, value);
        }

        @Override
        public UByte fetchB(Word address, DebugState state) throws Fault {
            return memory.fetchB(check(address, MmuFault.Kind.FETCH), state);
        }

        @Override
        public UByte readB(Word address, DebugState state) throws Fault {
            return memory.readB(check(address, MmuFault.Kind.READ), state);
        }

        @Override
        public void writeB(Word address, UByte value, DebugState state) throws Fault {
            var physical = check(address, MmuFault.Kind.WRITE);
            logWrite(physical);
            memory.writeB(physical, value, state);
        }

        @Override
        public void tick(BaseState state) {
            // The physical memory is ticked by the state
        }

        @Override
        public int size() {
            return memory.size();
        }

        @Override
        public void loadB(Word address, UByte value) {
            memory.loadB(translate(address), value);
        }

        @Override
        public void protect(Word start, int length, Permissions what) {
            memory.protect(start, length, what);
        }

        @Override
        public byte[] dumpBytes() {
            return memory.dumpBytes();
        }

        @Override
        public UByte peekB(Word address) {
            return memory.peekB(translate(address));
        }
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
        int o = offset(address);
        return o == TABLE || o == TABLE + 1 || o == MODE;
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
        case MODE -> UByte.of(mode);
        case FAULT_KIND -> UByte.of(faultKind);
        default -> throw new Fault("Nothing to read in the MMU at offset " + offset(address));
        };
    }

    @Override
    public void writeB(Word address, UByte value) throws Fault {
        switch (offset(address)) {
        case TABLE -> table = value.with(table.lo());
        case TABLE + 1 -> table = table.hi().with(value);
        case MODE -> {
            if (value.value() > TRANSLATE) {
                throw new Fault("The MMU mode must be 0, 1 or 2, not " + value.value());
            }
            mode = value.value();
        }
        default -> throw new Fault("Cannot write to the MMU at offset " + offset(address));
        }
    }

    private record SetRegisters(MmuDevice mmu, Word oldTable, int oldMode, Word newTable, int newMode)
            implements Action {
        @Override
        public void undo(DebugState state) {
            mmu.table = oldTable;
            mmu.mode = oldMode;
        }

        @Override
        public String getTrace() {
            return "mmu table: %04X->%04X mode: %d->%d".formatted(oldTable.value(), newTable.value(), oldMode,
                    newMode);
        }
    }

    @Override
    public void writeB(Word address, UByte value, DebugState state) throws Fault {
        var oldTable = table;
        var oldMode = mode;
        writeB(address, value);
        state.record(new SetRegisters(this, oldTable, oldMode, table, mode));
    }
}
