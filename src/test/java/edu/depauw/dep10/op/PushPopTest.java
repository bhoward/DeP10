package edu.depauw.dep10.op;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.dep10.Dep10Table;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.util.Word;

/**
 * Tests for Dep10Util (PUSHA/PUSHX/POPA/POPX/SWAPAX/SWAPHA/SWAPHX), merged into
 * main as part of the h_register/0.9.0 work. These instructions previously had no
 * test coverage at all.
 */
public class PushPopTest {

    private static Dep10State fresh() {
        var m = new Dep10Machine();
        var s = m.init(new Pep10Image());
        return s;
    }
    
    @Nested
    @DisplayName("PUSHA / PUSHX")
    class Push {

        @Test
        @DisplayName("PUSHA decrements SP by 2 and stores A at the new SP")
        void pusha() throws Fault {
            var s = fresh();
            s.setA(Word.of(0x1234));
            s.setSP(Word.of(0x1000));

            Dep10Table.PUSHA.execute(s);

            assertEquals(0x0FFE, s.getSP().value());
            assertEquals(0x1234, s.readW(s.getSP()).value());
        }

        @Test
        @DisplayName("PUSHX decrements SP by 2 and stores X at the new SP")
        void pushx() throws Fault {
            var s = fresh();
            s.setX(Word.of(0x5678));
            s.setSP(Word.of(0x1000));

            Dep10Table.PUSHX.execute(s);

            assertEquals(0x0FFE, s.getSP().value());
            assertEquals(0x5678, s.readW(s.getSP()).value());
        }
    }

    @Nested
    @DisplayName("POPA / POPX")
    class Pop {

        @Test
        @DisplayName("POPA loads A from the current SP and increments SP by 2")
        void popa() throws Fault {
            var s = fresh();
            s.setSP(Word.of(0x0FFE));
            s.writeW(Word.of(0x0FFE), Word.of(0xABCD));

            Dep10Table.POPA.execute(s);

            assertEquals(0xABCD, s.getA().value());
            assertEquals(0x1000, s.getSP().value());
        }

        @Test
        @DisplayName("POPX loads X from the current SP and increments SP by 2")
        void popx() throws Fault {
            var s = fresh();
            s.setSP(Word.of(0x0FFE));
            s.writeW(Word.of(0x0FFE), Word.of(0xCAFE));

            Dep10Table.POPX.execute(s);

            assertEquals(0xCAFE, s.getX().value());
            assertEquals(0x1000, s.getSP().value());
        }

        @Test
        @DisplayName("PUSHA followed by POPA round-trips A through the stack")
        void pushThenPopRoundTrips() throws Fault {
            var s = fresh();
            s.setA(Word.of(0x4242));
            s.setSP(Word.of(0x1000));

            Dep10Table.PUSHA.execute(s);
            s.setA(Word.of(0)); // clobber A to prove POPA actually restores it
            Dep10Table.POPA.execute(s);

            assertEquals(0x4242, s.getA().value());
            assertEquals(0x1000, s.getSP().value(), "SP should be back where it started");
        }
    }

    @Nested
    @DisplayName("SWAPAX / SWAPHA / SWAPHX")
    class Swap {

        @Test
        @DisplayName("SWAPAX exchanges A and X")
        void swapax() throws Fault {
            var s = fresh();
            s.setA(Word.of(0x1111));
            s.setX(Word.of(0x2222));

            Dep10Table.SWAPAX.execute(s);

            assertEquals(0x2222, s.getA().value());
            assertEquals(0x1111, s.getX().value());
        }

        @Test
        @DisplayName("SWAPHA exchanges H and A, leaving X untouched")
        void swapha() throws Fault {
            var s = fresh();
            s.setA(Word.of(0x1111));
            s.setX(Word.of(0x9999));
            s.setH(Word.of(0x3333));

            Dep10Table.SWAPHA.execute(s);

            assertEquals(0x3333, s.getA().value());
            assertEquals(0x1111, s.getH().value());
            assertEquals(0x9999, s.getX().value());
        }

        @Test
        @DisplayName("SWAPHX exchanges H and X, leaving A untouched")
        void swaphx() throws Fault {
            var s = fresh();
            s.setX(Word.of(0x2222));
            s.setA(Word.of(0x9999));
            s.setH(Word.of(0x4444));

            Dep10Table.SWAPHX.execute(s);

            assertEquals(0x4444, s.getX().value());
            assertEquals(0x2222, s.getH().value());
            assertEquals(0x9999, s.getA().value());
        }

        @Test
        @DisplayName("SWAPHA is its own inverse")
        void swaphaIsInvolution() throws Fault {
            var s = fresh();
            s.setA(Word.of(0x1111));
            s.setH(Word.of(0x3333));

            Dep10Table.SWAPHA.execute(s);
            Dep10Table.SWAPHA.execute(s);

            assertEquals(0x1111, s.getA().value());
            assertEquals(0x3333, s.getH().value());
        }

        @Test
        @DisplayName("SWAPHA then SWAPHX moves A's old value through H into X (documents the shared-H convention)")
        void swapChainDocumentsSharedHConvention() throws Fault {
            // This is the "finish one before starting the other" pattern Brian described:
            // move A's value into H, then move H's value into X.
            var s = fresh();
            s.setA(Word.of(0xAAAA));
            s.setX(Word.of(0xBBBB));
            s.setH(Word.of(0));

            Dep10Table.SWAPHA.execute(s); // H<->A: H=0xAAAA, A=0
            Dep10Table.SWAPHX.execute(s); // H<->X: H=0xBBBB, X=0xAAAA

            assertEquals(0xAAAA, s.getX().value());
            assertEquals(0xBBBB, s.getH().value());
            assertEquals(0, s.getA().value());
        }
    }
}
