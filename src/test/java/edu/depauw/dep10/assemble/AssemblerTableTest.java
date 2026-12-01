package edu.depauw.dep10.assemble;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import edu.depauw.dep10.driver.ErrorLog;
import edu.depauw.dep10.preprocess.Preprocessor;
import edu.depauw.dep10.preprocess.Sources;
import edu.depauw.dep10.simulator2.Table;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;
import edu.depauw.dep10.simulator2.pep10.Pep10Machine;

/**
 * The assembler looks up opcodes in the table of the machine it is given.
 */
public class AssemblerTableTest {
    private static Result assemble(String source, Table table) {
        var log = new ErrorLog();
        var sources = new Sources();
        sources.addString(source);
        var lines = new Preprocessor(log).preprocess(sources);
        return new Assembler(log, table).assemble(lines);
    }

    private static String object(String source, Table table) {
        var result = assemble(source, table);
        assertFalse(result.hasErrors());
        return result.toObjectFile().trim();
    }

    @Test
    public void pep10InstructionsAssemble() {
        var table = new Pep10Machine().getTable();
        assertTrue(object("ret\n", table).startsWith("01"));
        assertTrue(object("ldwa 0x1234,d\n", table).endsWith("12 34"));
    }

    @Test
    public void prefixIsEmittedFirst() {
        var table = new Dep10Machine().getTable();
        int code = table.lookup("tsta", "");
        assertTrue(code >= 256);
        var expected = String.format("%02X %02X", code >> 8, code & 255);
        assertTrue(object("tsta\n", table).startsWith(expected));
    }

    @Test
    public void prefixedOperandsFollowTheOpcode() {
        var table = new Dep10Machine().getTable();
        for (var entry : table.getCodes()) {
            int code = entry.getValue();
            var mode = entry.getKey().second();
            var mnemonic = entry.getKey().first();
            boolean operand = table.getOp(code).hasOperand();
            var source = operand ? mnemonic + " 0x1234" + (mode.equals("i") ? "" : "," + mode) : mnemonic;

            var expected = (code >= 256 ? String.format("%02X ", code >> 8) : "") + String.format("%02X", code & 255)
                    + (operand ? " 12 34" : "");
            assertTrue(object(source + "\n", table).startsWith(expected), source);
        }
    }

    @Test
    public void basicMachineRejectsDep10Instructions() {
        assertTrue(assemble("tsta\n", new Pep10Machine().getTable()).hasErrors());
        assertFalse(assemble("tsta\n", new Dep10Machine().getTable()).hasErrors());
    }
}
