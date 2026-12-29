package edu.depauw.dep10.simulator2.dep10;

import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.util.Word;

/**
 * A user-mode access that the MMU refused. It carries the virtual address and
 * the kind of access, so the machine can put them in the MMU's fault registers
 * and trap to the operating system.
 */
public class MmuFault extends Fault {
    private static final long serialVersionUID = 1L;

    /** The kind of access that was refused; the code is what the MMU reports. */
    public enum Kind {
        READ(1), WRITE(2), FETCH(3);

        private final int code;

        Kind(int code) {
            this.code = code;
        }

        public int code() {
            return code;
        }
    }

    private final transient Word address;
    private final Kind kind;

    public MmuFault(Word address, Kind kind) {
        super("%s of %04X refused by the MMU".formatted(kind, address.value()));
        this.address = address;
        this.kind = kind;
    }

    /** @return the virtual address of the refused access */
    public Word getAddress() {
        return address;
    }

    /** @return what the access was trying to do */
    public Kind getKind() {
        return kind;
    }
}
