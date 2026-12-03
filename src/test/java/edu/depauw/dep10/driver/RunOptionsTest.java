package edu.depauw.dep10.driver;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.simulator2.pep10.Pep10Machine;
import edu.depauw.dep10.util.Word;

/** Which OS the run command loads: nothing for --sys, the bare metal image for --bm, the full OS by default. */
class RunOptionsTest {
    /** The words of the top page of memory, where the OS images put their vectors and code. */
    private static int[] topPage(Pep10Image image) {
        var machine = new Pep10Machine(new ByteArrayInputStream(new byte[0]), System.out, new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
        var state = machine.init(image);
        int[] words = new int[128];
        for (int i = 0; i < words.length; i++) {
            words[i] = state.peekW(Word.of(0xFF00 + 2 * i)).value();
        }
        return words;
    }

    private static final int[] FRESH = topPage(new Pep10Image());

    private static Pep10Image load(CommandRun run, ErrorLog log) {
        var image = new Pep10Image();
        OsLoader.loadOS(run, image, log);
        return image;
    }

    @Test
    @DisplayName("--sys loads no OS at all")
    void sysLoadsNothing() {
        var run = new CommandRun();
        run.noOS = true;
        var log = new ErrorLog();
        assertArrayEquals(FRESH, topPage(load(run, log)));
        assertTrue(log.noErrors());
    }

    @Test
    @DisplayName("--bm loads the bare metal image and the default loads the full OS")
    void otherOptionsLoadAnOS() {
        var bm = new CommandRun();
        bm.bareMetal = true;
        assertFalse(Arrays.equals(FRESH, topPage(load(bm, new ErrorLog()))));

        assertFalse(Arrays.equals(FRESH, topPage(load(new CommandRun(), new ErrorLog()))));
    }

    @Test
    @DisplayName("--sys excludes --bm and --os")
    void sysExcludesTheOthers() {
        var both = new CommandRun();
        both.noOS = true;
        both.bareMetal = true;
        var log = new ErrorLog();
        load(both, log);
        assertFalse(log.noErrors());

        var named = new CommandRun();
        named.noOS = true;
        named.osName = "FULL";
        log = new ErrorLog();
        load(named, log);
        assertFalse(log.noErrors());
    }
}
