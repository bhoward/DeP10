package edu.depauw.dep10.op;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.dep10.Dep10Arith;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.dep10.Dep10State;
import edu.depauw.dep10.simulator2.dep10.Dep10Table;
import edu.depauw.dep10.simulator2.pep10.Mode;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.simulator2.pep10.Pep10Table;
import edu.depauw.dep10.util.Word;

/** Unit tests for the extension table TSTr, SXBr, SXWr, ADCr, SBCr (arithmetic table, prefix 0000 1000) and LEAr, SWAPr (utility table, prefix 0000 1001). */
public class Dep10ExtTest {

    private static final int A_SENTINEL = 0xBEEF;
    private static final int X_SENTINEL = 0xDEAD;

    private static Dep10State fresh() {
        var m = new Dep10Machine();
        var s = m.init(new Pep10Image());
        s.setA(Word.of(A_SENTINEL));
        s.setX(Word.of(X_SENTINEL));
        s.setH(Word.of(0x1234));
        return s;
    }

    @Test
    @DisplayName("TSTA/TSTX set the same flags as CPWr 0,i and change nothing else")
    void tstMatchesCompareWithZero() throws Fault {
        int[] vals = { 0, 1, 0x7FFF, 0x8000, 0xFFFF, 0x1234 };
        for (int v : vals) {
            var t = fresh();
            t.setA(Word.of(v));
            t.setX(Word.of(v));
            var c = fresh();
            c.setA(Word.of(v));
            c.setX(Word.of(v));
            c.setOperand(Word.of(0));

            Dep10Arith.TSTA.execute(t);
            Pep10Table.CPWA.exec(c, Mode.I);
            assertEquals(c.getN(), t.getN(), "TSTA N for " + v);
            assertEquals(c.getZ(), t.getZ(), "TSTA Z for " + v);
            assertEquals(c.getV(), t.getV(), "TSTA V for " + v);
            assertEquals(c.getC(), t.getC(), "TSTA C for " + v);
            assertEquals(v, t.getA().value(), "TSTA must not change A");

            Dep10Arith.TSTX.execute(t);
            Pep10Table.CPWX.exec(c, Mode.I);
            assertEquals(c.getN(), t.getN(), "TSTX N for " + v);
            assertEquals(c.getZ(), t.getZ(), "TSTX Z for " + v);
            assertEquals(c.getV(), t.getV(), "TSTX V for " + v);
            assertEquals(c.getC(), t.getC(), "TSTX C for " + v);
            assertEquals(v, t.getX().value(), "TSTX must not change X");
        }
    }

    @Test
    @DisplayName("SXBA sign-extends the low byte of A, X untouched")
    void sxba() throws Fault {
        var s = fresh();
        s.setA(Word.of(0x1280));
        Dep10Arith.SXBA.execute(s);
        assertEquals(0xFF80, s.getA().value());
        assertTrue(s.getN());
        assertFalse(s.getZ());
        assertEquals(X_SENTINEL, s.getX().value());

        s.setA(Word.of(0xFF7F));
        Dep10Arith.SXBA.execute(s);
        assertEquals(0x007F, s.getA().value());
        assertFalse(s.getN());

        s.setA(Word.of(0xAB00));
        Dep10Arith.SXBA.execute(s);
        assertEquals(0, s.getA().value());
        assertTrue(s.getZ());
    }

    @Test
    @DisplayName("SXBX sign-extends the low byte of X, A untouched")
    void sxbx() throws Fault {
        var s = fresh();
        s.setX(Word.of(0x00FF));
        Dep10Arith.SXBX.execute(s);
        assertEquals(0xFFFF, s.getX().value());
        assertTrue(s.getN());
        assertEquals(A_SENTINEL, s.getA().value());
    }

    @Test
    @DisplayName("SXWA / SXWX put the sign extension in H and leave the register alone")
    void sxw() throws Fault {
        var s = fresh();
        s.setA(Word.of(0x8000));
        Dep10Arith.SXWA.execute(s);
        assertEquals(0xFFFF, s.getH().value());
        assertEquals(0x8000, s.getA().value());
        assertTrue(s.getN());

        s.setA(Word.of(0x7FFF));
        Dep10Arith.SXWA.execute(s);
        assertEquals(0, s.getH().value());
        assertFalse(s.getN());

        s.setX(Word.of(0xFFFE));
        Dep10Arith.SXWX.execute(s);
        assertEquals(0xFFFF, s.getH().value());
        assertEquals(0xFFFE, s.getX().value());
        assertEquals(0x7FFF, s.getA().value(), "SXWX must not touch A");

        s.setX(Word.of(0));
        Dep10Arith.SXWX.execute(s);
        assertEquals(0, s.getH().value());
        assertTrue(s.getZ());
    }

    @Test
    @DisplayName("ADCA with C clear is ADDA, with C set adds one more")
    void adcMatchesAddWhenCarryClear() throws Fault {
        Random rnd = new Random(10);
        for (int i = 0; i < 2000; i++) {
            int a = rnd.nextInt(0x10000);
            int o = rnd.nextInt(0x10000);
            for (boolean c : new boolean[] { false, true }) {
                var s = fresh();
                s.setA(Word.of(a));
                s.setOperand(Word.of(o));
                s.setC(c);
                Dep10Arith.ADCA.exec(s, Mode.I);

                int expected = a + o + (c ? 1 : 0);
                assertEquals(expected & 0xFFFF, s.getA().value(), "ADCA " + a + "+" + o + "+" + c);
                assertEquals(expected > 0xFFFF, s.getC(), "ADCA carry " + a + "+" + o + "+" + c);
                int sa = (short) a, so = (short) o;
                int sr = sa + so + (c ? 1 : 0);
                assertEquals(sr != (short) sr, s.getV(), "ADCA overflow " + a + "+" + o + "+" + c);
                assertEquals((expected & 0xFFFF) == 0, s.getZ());
                assertEquals((expected & 0x8000) != 0, s.getN());
                assertEquals(X_SENTINEL, s.getX().value());

                if (!c) {
                    var t = fresh();
                    t.setA(Word.of(a));
                    t.setOperand(Word.of(o));
                    Pep10Table.ADDA.exec(t, Mode.I);
                    assertEquals(t.getA(), s.getA());
                    assertEquals(t.getV(), s.getV());
                    assertEquals(t.getC(), s.getC());
                }
            }
        }
    }

    @Test
    @DisplayName("ADCX adds to X and leaves A alone")
    void adcx() throws Fault {
        var s = fresh();
        s.setX(Word.of(0xFFFF));
        s.setOperand(Word.of(0));
        s.setC(true);
        Dep10Arith.ADCX.exec(s, Mode.I);
        assertEquals(0, s.getX().value());
        assertTrue(s.getC());
        assertTrue(s.getZ());
        assertEquals(A_SENTINEL, s.getA().value());
    }

    @Test
    @DisplayName("SBCA with C set is SUBA, with C clear borrows one more")
    void sbcMatchesSubWhenCarrySet() throws Fault {
        Random rnd = new Random(11);
        for (int i = 0; i < 2000; i++) {
            int a = rnd.nextInt(0x10000);
            int o = rnd.nextInt(0x10000);
            for (boolean c : new boolean[] { false, true }) {
                var s = fresh();
                s.setA(Word.of(a));
                s.setOperand(Word.of(o));
                s.setC(c);
                Dep10Arith.SBCA.exec(s, Mode.I);

                int borrow = c ? 0 : 1;
                int expected = a - o - borrow;
                assertEquals(expected & 0xFFFF, s.getA().value(), "SBCA " + a + "-" + o + " c=" + c);
                assertEquals(expected >= 0, s.getC(), "SBCA no-borrow carry " + a + "-" + o + " c=" + c);
                int sr = (short) a - (short) o - borrow;
                assertEquals(sr != (short) sr, s.getV(), "SBCA overflow " + a + "-" + o + " c=" + c);
                assertEquals((expected & 0xFFFF) == 0, s.getZ());
                assertEquals((expected & 0x8000) != 0, s.getN());

                if (c) {
                    var t = fresh();
                    t.setA(Word.of(a));
                    t.setOperand(Word.of(o));
                    Pep10Table.SUBA.exec(t, Mode.I);
                    assertEquals(t.getA(), s.getA());
                    assertEquals(t.getV(), s.getV());
                    assertEquals(t.getC(), s.getC());
                }
            }
        }
    }

    @Test
    @DisplayName("SBCX subtracts from X and leaves A alone")
    void sbcx() throws Fault {
        var s = fresh();
        s.setX(Word.of(5));
        s.setOperand(Word.of(5));
        s.setC(false);
        Dep10Arith.SBCX.exec(s, Mode.I);
        assertEquals(0xFFFF, s.getX().value());
        assertFalse(s.getC(), "borrow out");
        assertEquals(A_SENTINEL, s.getA().value());
    }

    @Test
    @DisplayName("LEAA / LEAX load the effective address without reading memory")
    void lea() throws Fault {
        var s = fresh();
        s.setSP(Word.of(0x1000));
        s.writeW(Word.of(0x1004), Word.of(0x7777));
        s.setOperand(Word.of(4));
        Dep10Table.LEAA.exec(s, Mode.S);
        assertEquals(0x1004, s.getA().value());
        assertEquals(0x7777, s.readW(Word.of(0x1004)).value(), "memory unchanged");
        assertFalse(s.getZ());

        s.setOperand(Word.of(0x2000));
        Dep10Table.LEAX.exec(s, Mode.D);
        assertEquals(0x2000, s.getX().value());

        s.setX(Word.of(6));
        s.setOperand(Word.of(0x3000));
        Dep10Table.LEAA.exec(s, Mode.X);
        assertEquals(0x3006, s.getA().value());

        s.setOperand(Word.of(0));
        Dep10Table.LEAA.exec(s, Mode.D);
        assertTrue(s.getZ());
    }

    @Test
    @DisplayName("LEAA is not available in immediate mode")
    void leaHasNoImmediateMode() {
        var m = new Dep10Machine();
        var t = m.getTable();
        
        assertEquals(-1, t.lookup("LEAA", "i"));
        assertEquals(-1, t.lookup("SWAPA", "i"));
        assertTrue(t.lookup("LEAA", "s") > 0);
    }

    @Test
    @DisplayName("SWAPA / SWAPX exchange a register with memory")
    void swap() throws Fault {
        var s = fresh();
        s.writeW(Word.of(0x2000), Word.of(0x0042));
        s.setOperand(Word.of(0x2000));
        Dep10Table.SWAPA.exec(s, Mode.D);
        assertEquals(0x0042, s.getA().value());
        assertEquals(A_SENTINEL, s.readW(Word.of(0x2000)).value());
        assertEquals(X_SENTINEL, s.getX().value());

        s.writeW(Word.of(0x2002), Word.of(0));
        s.setOperand(Word.of(0x2002));
        Dep10Table.SWAPX.exec(s, Mode.D);
        assertEquals(0, s.getX().value());
        assertEquals(X_SENTINEL, s.readW(Word.of(0x2002)).value());
        assertTrue(s.getZ());
        assertEquals(0x0042, s.getA().value(), "SWAPX must not touch A");
    }

    @Test
    @DisplayName("Opcodes are reachable through Pep10.table: arithmetic table is prefix 0x08, utility table prefix 0x09")
    void tableWiring() {
        var m = new Dep10Machine();
        var t = m.getTable();
        
        assertEquals((8 << 8) | 2, t.lookup("TSTA", ""));
        assertEquals((8 << 8) | 160, t.lookup("ADCA", "i"));
        assertEquals((9 << 8) | 43, t.lookup("SWAPX", "s"));
        assertSame(Dep10Arith.SXWX, t.getOp((8 << 8) | 7));
    }

    @Test
    @DisplayName("Two-register arithmetic opcodes are laid out as 000nrxxx: A form at 16k, X form at 16k + 8")
    void arithmeticLayout() {
        var m = new Dep10Machine();
        var t = m.getTable();
        
        String[] families = { "MUL", "DIV", "MOD", "UDIV", "UMOD", "SMUL", "UMUL", "SDM", "UDM", "ADC", "SBC" };
        for (int k = 0; k < families.length; k++) {
            int a = t.lookup(families[k] + "A", "i") & 255;
            int x = t.lookup(families[k] + "X", "i") & 255;
            assertEquals(16 * (k + 1), a, families[k] + "A");
            assertEquals(16 * (k + 1) + 8, x, families[k] + "X");
        }
        // MULr is 0001rxxx
        assertEquals(1, (t.lookup("MULA", "i") & 255) >> 4);
        assertEquals(1, (t.lookup("MULX", "i") & 255) >> 4);
        // unary instructions all sit between 1 and 15
        for (String s : new String[] { "TSTA", "TSTX", "SXBA", "SXBX", "SXWA", "SXWX" }) {
            int code = t.lookup(s, "") & 255;
            assertTrue(code >= 1 && code <= 15, s);
        }
    }
}
