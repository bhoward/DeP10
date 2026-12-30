package edu.depauw.dep10.simulator2.common;

import java.util.Arrays;

import edu.depauw.dep10.simulator2.DebugState;
import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.Permissions;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * An overlay on another {@link MemoryDevice} that simulates ROM, in every mode:
 * a write to a ROM address raises a {@link Fault}, and nothing else is checked.
 * Reads and instruction fetches are always allowed here; what user mode may read,
 * write or execute is the MMU's job.
 * <p>
 * An image says which of its segments are ROM through the flags of its sections:
 * a segment that can be executed but not written (flags with x and no w) is
 * system code, so it is ROM. Everything else, including a segment with no flags,
 * is ordinary RAM. Loading an image goes through {@link #loadB(Word, UByte)},
 * which can fill ROM before the machine runs.
 */
public class RomMemoryDevice implements MemoryDevice {
    private final MemoryDevice inner;
    private final boolean[] rom;

    /**
     * Construct an overlay on the given memory. At first none of it is ROM.
     * 
     * @param inner
     */
    public RomMemoryDevice(MemoryDevice inner) {
        this.inner = inner;
        this.rom = new boolean[inner.size()];
    }

    /**
     * Make a range of addresses ROM or RAM, according to the permissions an image
     * gives it: ROM if the range may be executed and not written.
     * 
     * @param start  the first address in the range
     * @param length the number of bytes in the range
     * @param what   the flags of the section that holds the range
     * @throws IllegalArgumentException if the range does not fit in the memory
     */
    @Override
    public void protect(Word start, int length, Permissions what) {
        int first = start.value();
        if (length < 0 || first + length > rom.length) {
            throw new IllegalArgumentException(
                    "Range %04X, length %d does not fit in %d bytes of memory".formatted(first, length, rom.length));
        }
        Arrays.fill(rom, first, first + length, what.execute() && !what.write());
    }

    /**
     * @param address
     * @return true if the address is ROM
     */
    public boolean isRom(Word address) {
        return rom[address.value()];
    }

    private static Fault denied(Word address) {
        return new Fault("Write to ROM at %04X".formatted(address.value()));
    }

    @Override
    public boolean canFetchB(Word address) {
        return true;
    }

    @Override
    public boolean canReadB(Word address) {
        return true;
    }

    @Override
    public boolean canWriteB(Word address) {
        return !isRom(address);
    }

    @Override
    public UByte fetchB(Word address) throws Fault {
        return inner.fetchB(address);
    }

    @Override
    public UByte readB(Word address) throws Fault {
        return inner.readB(address);
    }

    @Override
    public void writeB(Word address, UByte value) throws Fault {
        if (isRom(address)) {
            throw denied(address);
        }
        inner.writeB(address, value);
    }

    @Override
    public int size() {
        return inner.size();
    }

    @Override
    public void loadB(Word address, UByte value) {
        inner.loadB(address, value);
    }

    @Override
    public void tick(BaseState state) {
        inner.tick(state);
    }

    // These are for use in debug mode

    @Override
    public void untick() {
        inner.untick();
    }

    @Override
    public UByte fetchB(Word address, DebugState state) throws Fault {
        return inner.fetchB(address, state);
    }

    @Override
    public UByte readB(Word address, DebugState state) throws Fault {
        return inner.readB(address, state);
    }

    @Override
    public void writeB(Word address, UByte value, DebugState state) throws Fault {
        if (isRom(address)) {
            throw denied(address);
        }
        inner.writeB(address, value, state);
    }

    @Override
    public UByte peekB(Word address) {
        return inner.peekB(address);
    }

    @Override
    public byte[] dumpBytes() {
        return inner.dumpBytes();
    }
}
