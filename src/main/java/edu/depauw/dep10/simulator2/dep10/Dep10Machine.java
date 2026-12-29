package edu.depauw.dep10.simulator2.dep10;

import java.io.InputStream;
import java.io.PrintStream;

import edu.depauw.dep10.simulator2.DebugState;
import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.Image;
import edu.depauw.dep10.simulator2.Machine;
import edu.depauw.dep10.simulator2.Operation;
import edu.depauw.dep10.simulator2.Shutdown;
import edu.depauw.dep10.simulator2.State;
import edu.depauw.dep10.simulator2.Table;
import edu.depauw.dep10.simulator2.common.BaseState;
import edu.depauw.dep10.simulator2.common.PlainMemoryDevice;
import edu.depauw.dep10.simulator2.common.ProtectedMemoryDevice;
import edu.depauw.dep10.simulator2.common.RegisterFile;
import edu.depauw.dep10.simulator2.common.ShutdownDevice;
import edu.depauw.dep10.simulator2.common.StreamingConsoleDevice;
import edu.depauw.dep10.simulator2.pep10.Pep10Machine;
import edu.depauw.dep10.simulator2.pep10.Pep10Table;
import edu.depauw.dep10.simulator2.pep10.UnimplementedInstruction;
import edu.depauw.dep10.util.Word;

/**
 * Configuration class for the DeP10 machine: Pep/10 with the extension
 * instructions, the H register, the real time clock, and a random number
 * generator.
 */
public class Dep10Machine implements Machine {
	private static final int MEMORY_SIZE = 65536;

	/**
	 * The real time clock occupies the 16-byte slice 0xFF00 to 0xFF0F of the I/O
	 * page.
	 */
	public static final Word CLOCK = Word.of(0xFF00);

	/**
	 * The random number generator occupies the 16-byte slice 0xFF40 to 0xFF4F of
	 * the I/O page.
	 */
	public static final Word RANDOM = Word.of(0xFF40);

	/**
	 * The countdown timer occupies the first three bytes of the 16-byte slice
	 * 0xFF10 to 0xFF1F: the countdown word, then a status byte. The OS refers to
	 * it by this constant, so it can move without changing the programs.
	 */
	public static final Word TIMER = Word.of(0xFF10);

	/**
	 * The MMU occupies the first six bytes of the 16-byte slice 0xFF20 to 0xFF2F:
	 * the table register, the fault address, the mode register and the fault kind.
	 */
	public static final Word MMU = Word.of(0xFF20);

	private static final ExtensibleTable TABLE;

	private final InputStream in;
	private final PrintStream out;
	private final PrintStream err;

	static {
		TABLE = new ExtensibleTable(Pep10Table.UNIMPLEMENTED);
		Dep10Table.installDep10(TABLE);
	}

	/**
	 * A machine whose console is connected to the standard streams.
	 */
	public Dep10Machine() {
		this(System.in, System.out, System.err);
	}

	/**
	 * A machine whose console reads characters from the given input stream and
	 * writes them to the given output stream. Faults and other errors are reported
	 * to the error stream.
	 */
	public Dep10Machine(InputStream in, PrintStream out, PrintStream err) {
		this.in = in;
		this.out = out;
		this.err = err;
	}

	@Override
	public Table getTable() {
		return TABLE;
	}

	@Override
	public Dep10State init(Image image) {
		var memory = new ProtectedMemoryDevice(new PlainMemoryDevice(MEMORY_SIZE));
		var registerFile = new RegisterFile(Dep10Registers.DESCRIPTOR);
		var state = new Dep10State(memory, registerFile);

		var console = new StreamingConsoleDevice(Pep10Machine.CHARIN, in, out);
		var shutdown = new ShutdownDevice(Pep10Machine.SHUTDOWN);

		state.mount(Pep10Machine.CHARIN, console);
		state.mount(Pep10Machine.SHUTDOWN, shutdown);
		state.mount(CLOCK, new ClockDevice(CLOCK));
		state.mount(RANDOM, new RandomDevice(RANDOM, RandomSource.entropy()));
		state.mount(TIMER, new TimerDevice(TIMER));
		var mmu = new MmuDevice(MMU, memory);
		state.mount(MMU, mmu);
		state.setMmu(mmu);

		image.loadInto(memory);
		initializeRegisters(state);

		return state;
	}

	@Override
	public Dep10DebugState initDebug(Image image) {
		var memory = new ProtectedMemoryDevice(new PlainMemoryDevice(MEMORY_SIZE));
		var registerFile = new RegisterFile(Dep10Registers.DESCRIPTOR);
		var state = new Dep10DebugState(memory, registerFile);

		var console = new StreamingConsoleDevice(Pep10Machine.CHARIN, in, out);
		var shutdown = new ShutdownDevice(Pep10Machine.SHUTDOWN);

		state.mount(Pep10Machine.CHARIN, console);
		state.mount(Pep10Machine.SHUTDOWN, shutdown);
		state.mount(CLOCK, new ClockDevice(CLOCK));
		var source = new SeededSource(SeededSource.DEFAULT_SEED);
		state.mount(RANDOM, new RandomDevice(RANDOM, source));
		state.mount(TIMER, new TimerDevice(TIMER));
		var mmu = new MmuDevice(MMU, memory);
		state.mount(MMU, mmu);
		state.setMmu(mmu);

		image.loadInto(memory);
		initializeRegisters(state);
		state.getStep(); // Clear the trace after initialization

		return state;
	}

	private void initializeRegisters(Dep10Registers state) {
		try {
			state.setPC(state.readW(Pep10Machine.INITIAL_PC));
			state.setSP(state.readW(Pep10Machine.INITIAL_SP));
			state.setSupervisor(true); // the machine boots in supervisor mode
		} catch (Fault fault) {
			err.println("Unable to initialize machine registers: " + fault.getMessage());
		}
	}

	@Override
	public Operation fetch(State state) throws Fault {
		var s = (Dep10Registers) state;
		var b = (BaseState) state;

		// Devices are only asked about interrupts in user mode; supervisor mode
		// (where every trap handler starts) runs until it returns with SRET
		if (!s.isSupervisor()) {
			var request = b.pollInterrupt();
			if (request.isPresent()) {
				s.setIR1(Word.of(0));
				s.setOperand(request.get().base());
				trap(s);
			}
		}

		if (state instanceof MmuState mmuState) {
			mmuState.beginInstruction();
		}

		var first = s.fetchB(s.getPC());
		s.setPC(s.getPC().plus(1));
		s.setOpCode(first);

		var op = TABLE.getOp(first);
		if (op instanceof ExtensibleTable.Prefix prefix) {
			var second = s.fetchB(s.getPC());
			s.setPC(s.getPC().plus(1));
			s.setIR1(Word.of((first.value() << 8) | second.value()));
			op = prefix.getTable().getOp(second);
		}

		return op;
	}

	@Override
	public void handle(Fault fault, State state) {
		switch (fault) {
		case Shutdown s:
			state.pause();
			break;

		case MmuFault f:
			try {
				// Take back the instruction, tell the OS what was refused, and trap with
				// IR1 = 0 and the operand the MMU's base address, as for a device
				var mmuState = (MmuState) state;
				mmuState.undoInstruction();
				if (state instanceof DebugState debug) {
					mmuState.getMmu().setFault(f, debug);
				} else {
					mmuState.getMmu().setFault(f);
				}
				mmuState.setIR1(Word.of(0));
				mmuState.setOperand(MMU);
				trap(mmuState);
			} catch (Fault e) {
				err.println(e.getMessage());
				state.pause();
			}
			break;

		case UnimplementedInstruction u:
			try {
                trap((Dep10Registers) state);
            } catch (Fault e) {
                // This shouldn't happen
                err.println(e.getMessage());
                state.pause();
            }
			break;

		default:
			err.println(fault.getMessage());
			state.pause();
		}
	}

    /**
     * Create a trap frame on the system stack.
     * 
     * @param state
     * @throws Fault 
     */
    public static void trap(Dep10Registers state) throws Fault {
        // The frame holds the mode that was interrupted. The handler's side runs in
        // supervisor mode, which also keeps the frame out of the MMU's way.
        var flags = state.getFlags();
        state.setSupervisor(true);

        var t = state.readW(Pep10Machine.INITIAL_SP);
        
        state.writeW(t.plus(-2), state.getOperand());
        state.writeW(t.plus(-4), state.getIR1());
        state.writeW(t.plus(-6), state.getSP());
        state.writeW(t.plus(-8), state.getPC());
        state.writeW(t.plus(-10), state.getX());
        state.writeW(t.plus(-12), state.getA());
        state.writeB(t.plus(-13), flags);

        state.setSP(t.plus(-13));
        state.setPC(state.readW(Pep10Machine.TRAP_HANDLER_POINTER));
    }
}
