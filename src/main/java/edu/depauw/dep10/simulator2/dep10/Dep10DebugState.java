package edu.depauw.dep10.simulator2.dep10;

import edu.depauw.dep10.simulator2.common.DebugBaseState;
import edu.depauw.dep10.simulator2.common.MemoryDevice;
import edu.depauw.dep10.simulator2.common.RegisterFile;

/**
 * Convenience subclass of DebugBaseState with the Dep10Registers methods mixed
 * in.
 */
public class Dep10DebugState extends DebugBaseState implements MmuState {
    public Dep10DebugState(MemoryDevice memory, RegisterFile registerFile) {
        super(memory, registerFile);
    }

    private MmuDevice mmu;

    @Override
    public MmuDevice getMmu() {
        return mmu;
    }

    /**
     * Put an MMU in front of the memory for user mode. In supervisor mode, and
     * whenever the MMU's mode register is zero, nothing changes.
     */
    public void setMmu(MmuDevice mmu) {
        this.mmu = mmu;
    }

    @Override
    protected MemoryDevice currentMemory() {
        return isMapped() ? mmu.userMemory() : super.currentMemory();
    }

    @Override
    protected boolean devicesVisible() {
        return !isMapped();
    }
}
