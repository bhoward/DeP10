package edu.depauw.dep10.resources;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import edu.depauw.dep10.assemble.Assembler;
import edu.depauw.dep10.assemble.Result;
import edu.depauw.dep10.driver.ErrorLog;
import edu.depauw.dep10.preprocess.Preprocessor;
import edu.depauw.dep10.preprocess.Sources;
import edu.depauw.dep10.simulator2.AbstractController;
import edu.depauw.dep10.simulator2.Image;
import edu.depauw.dep10.simulator2.Machine;
import edu.depauw.dep10.simulator2.State;
import edu.depauw.dep10.simulator2.pep10.Pep10Image;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.util.Word;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Shared helper for tests that assemble and run a full .pep source string
 * (driver code plus one or more .INCLUDELIB library routines) against the
 * real preprocessor, assembler, and the new simulator (simulator2), rather than
 * unit-testing a single opcode in isolation. This is for library routines
 * written in DeP10 assembly itself (int32.pep), which have no
 * single Java class to unit-test directly.
 *
 * Driver code must come first in the source, with any .INCLUDELIB directives
 * placed after the halt sequence but before .END: execution starts at
 * address 0 and falls straight into whatever is physically first, so a
 * library placed first would be executed instead of jumped into.
 *
 * Tests that still need the old simulator (supervisor mode, MMU, timer, traps)
 * use {@link OldPepHarness}.
 */
public final class PepHarness {
    private PepHarness() {}

    /** Default step cap, generous for these routines (32-bit division is the heaviest, well under this). */
    private static final int DEFAULT_STEP_LIMIT = 200_000;

    /** How long to wait for a run to finish before giving up, in seconds. */
    private static final int TIMEOUT_SECONDS = 60;

    public static State run(String source) {
        return run(source, DEFAULT_STEP_LIMIT);
    }

    public static State run(String source, int stepLimit) {
        return run(source, stepLimit, null);
    }

    /** As above, with the given text supplied as the console input (read through charIn). */
    public static State run(String source, int stepLimit, String input) {
        return execute(image(assemble(source)), stepLimit, input, new ByteArrayOutputStream());
    }

    /** Runs a program and returns everything it wrote to the console output. */
    public static String runForOutput(String source, int stepLimit) {
        return runForOutput(source, stepLimit, null);
    }

    /** As above, with the given text supplied as the console input. */
    public static String runForOutput(String source, int stepLimit, String input) {
        var out = new ByteArrayOutputStream();
        execute(image(assemble(source)), stepLimit, input, out);
        return out.toString(StandardCharsets.US_ASCII);
    }

    /**
     * Assembles source as System Code and runs it with no OS image, like the editor does for a file that brings
     * its own kernel. Returns the final state.
     */
    public static State runSystem(String source, int stepLimit) {
        return runSystem(source, stepLimit, new ByteArrayOutputStream());
    }

    /** As above, writing the console output to out. */
    public static State runSystem(String source, int stepLimit, ByteArrayOutputStream out) {
        var image = new Pep10Image();
        image.addString(assembleSystem(source));
        return execute(image, stepLimit, null, out);
    }

    /** As runSystem, but returns everything the program wrote to the console output. */
    public static String runSystemForOutput(String source, int stepLimit) {
        var out = new ByteArrayOutputStream();
        runSystem(source, stepLimit, out);
        return out.toString(StandardCharsets.US_ASCII);
    }

    /** Reads a 16-bit memory word, for checking a fixed scratch address the driver code wrote a result to. */
    public static int mem(State state, int addr) {
        return state.peekW(Word.of(addr)).value();
    }

    /**
     * The bare metal OS image followed by the object code. The OS image marks the vectors as not readable,
     * which only supervisor mode can get around, and the new simulator has no supervisor mode yet. So the
     * permission flags are dropped, and the whole image loads as ordinary memory.
     */
    private static Image image(String obj) {
        String os;
        try (var in = PepHarness.class.getResourceAsStream("/pep10baremetal.pepo")) {
            os = new String(in.readAllBytes(), StandardCharsets.US_ASCII);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }

        var image = new Pep10Image();
        image.addString(os.replaceAll("\\[([0-9A-Fa-f]{4})[^\\]]*\\]", "[$1]"));
        image.addString(obj);
        return image;
    }

    /**
     * Runs the image on a DeP10 (fancy) machine for at most stepLimit steps and returns the final state. If the
     * program has not halted by then, the state is still running, which a test can check with isRunning().
     */
    private static State execute(Image image, int stepLimit, String input, ByteArrayOutputStream out) {
        var in = new ByteArrayInputStream(input == null ? new byte[0] : input.getBytes(StandardCharsets.US_ASCII));
        Machine machine = new Dep10Machine(in, new PrintStream(out, true, StandardCharsets.US_ASCII),
                new PrintStream(new ByteArrayOutputStream()));

        var control = new AbstractController(machine, image) {
            @Override
            protected void doCycle() {
                for (int n = 0; n < stepLimit && state.isRunning(); n++) {
                    doStep();
                }
            }
        };

        var done = new CountDownLatch(1);
        control.run(finished -> done.countDown());
        try {
            if (!done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                control.pause();
                fail("Program did not finish within " + TIMEOUT_SECONDS + " seconds");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("Interrupted while waiting for the program");
        }
        return control.getState();
    }

    /** Preprocesses and assembles a source string, failing the test on any error. Returns the object file text. */
    public static String assemble(String source) {
        return assembleResult(source).toObjectFile();
    }

    /**
     * Assembles source as "Pep/10 System Code": only the standard macros are included, no OS header.
     * This is what the GUI picks for a file with .SECTION lines. Returns the object file text.
     */
    public static String assembleSystem(String source) {
        var log = new ErrorLog();
        Sources sources = new Sources();
        sources.addResource("/stdmacro.pep", log);
        sources.addString(source);

        var preprocessor = new Preprocessor(log);
        var lines = preprocessor.preprocess(sources);
        if (!log.noErrors()) {
            fail("Preprocess errors: " + log.getMessages());
        }

        var assembler = new Assembler(log);
        Result result = assembler.assemble(lines);
        if (!log.noErrors() || result.hasErrors()) {
            var sw = new java.io.StringWriter();
            result.printErrors(new java.io.PrintWriter(sw));
            fail("Assemble errors: " + log.getMessages() + "\n" + sw);
        }
        return result.toObjectFile();
    }

    /** As assemble, but returns the whole assembler Result (sections, symbols) instead of the object text. */
    public static Result assembleResult(String source) {
        var log = new ErrorLog();
        Sources sources = new Sources();
        sources.addResource("/pep10baremetal.peph", log);
        sources.addString(source);

        var preprocessor = new Preprocessor(log);
        var lines = preprocessor.preprocess(sources);

        if (!log.noErrors()) {
            fail("Preprocess errors: " + log.getMessages());
        }

        var assembler = new Assembler(log);
        Result result = assembler.assemble(lines);

        if (!log.noErrors() || result.hasErrors()) {
            var sw = new java.io.StringWriter();
            result.printErrors(new java.io.PrintWriter(sw));
            fail("Assemble errors: " + log.getMessages() + "\n" + sw);
        }

        return result;
    }
}
