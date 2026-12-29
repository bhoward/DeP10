package edu.depauw.dep10.simulator2.dep10;

/**
 * A machine state with an MMU in front of its memory for user mode. It can take
 * a user instruction back when the MMU refuses one of its accesses, so that the
 * operating system sees the machine as it was before the instruction began.
 */
public interface MmuState extends Dep10Registers {
    /** @return the MMU, or null if there is none */
    MmuDevice getMmu();

    /** Remember the registers as they are now. */
    void saveRegisters();

    /** Put the registers back as they were when they were last remembered. */
    void restoreRegisters();

    /**
     * @return true if the next access is a user-mode access that goes through the
     *         MMU
     */
    default boolean isMapped() {
        var mmu = getMmu();
        return mmu != null && mmu.isEnabled() && !isSupervisor();
    }

    /**
     * Called before each instruction. If the MMU will check it, remember the
     * registers and start a new log of the bytes that the instruction writes.
     */
    default void beginInstruction() {
        if (isMapped()) {
            saveRegisters();
            getMmu().clearWriteLog();
        }
    }

    /**
     * Take back the instruction that began at the last {@link #beginInstruction()}:
     * put the registers back and the bytes that it wrote.
     */
    default void undoInstruction() {
        restoreRegisters();
        getMmu().undoWrites();
    }
}
