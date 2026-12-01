package edu.depauw.dep10.assemble;

import java.util.List;

import edu.depauw.dep10.driver.ErrorLog;
import edu.depauw.dep10.preprocess.Line;
import edu.depauw.dep10.simulator2.Table;
import edu.depauw.dep10.simulator2.dep10.Dep10Machine;

public class Assembler {
    private Result result;
    private ErrorLog log;
    private Table table;

    /**
     * Assemble for the DeP10 machine, which includes all of the Pep/10
     * instructions.
     */
    public Assembler(ErrorLog log) {
        this(log, new Dep10Machine().getTable());
    }

    /**
     * Assemble for a machine, using the given table (see
     * {@link edu.depauw.dep10.simulator2.Machine#getTable()}) to look up opcodes.
     */
    public Assembler(ErrorLog log, Table table) {
        this.result = new Result();
        this.log = log;
        this.table = table;
    }

    public Result assemble(List<Line> lines) {
        for (var line : lines) {
            result.addLine(line);

            try {
                switch (line) {
                case Line(var label, var command, var args, var comment, var log):
                    // Handle .EQUATE separately, because its label is different
                    if (command.equalsIgnoreCase(".EQUATE")) {
                        equate(label, args);
                        continue;
                    }

                    if (!label.isEmpty()) {
                        result.addLabel(label);
                    }

                    if (line.isCommented()) {
                        continue;
                    }

                    if (command.equalsIgnoreCase(".ALIGN")) {
                        align(args);
                    } else if (command.equalsIgnoreCase(".ASCII")) {
                        ascii(args);
                    } else if (command.equalsIgnoreCase(".BLOCK")) {
                        block(args);
                    } else if (command.equalsIgnoreCase(".BYTE")) {
                        byt(args);
                    } else if (command.equalsIgnoreCase(".EXPORT")) {
                        export(args);
                    } else if (command.equalsIgnoreCase(".ORG")) {
                        org(args);
                    } else if (command.equalsIgnoreCase(".SECTION")) {
                        section(args);
                    } else if (command.equalsIgnoreCase(".WORD")) {
                        word(args);
                    } else if (command.startsWith(".")) {
                        // Ignore other directives here: .INPUT, .OUTPUT
                    } else if (command.isEmpty()) {
                        // Skip this line, except for the listing
                        if (args != null && !args.isEmpty()) {
                            line.logError("Arguments present with no command");
                        }
                    } else {
                        op(command, args);
                    }
                }
            } catch (LineError e) {
                line.logError(e.getMessage());
            }
        }

        // Now pack the sections in the Result and resolve the relative addresses
        result.resolveObjects(log);

        return result;
    }

    private void equate(String label, List<Value> args) throws LineError {
        checkOneArg(args);
        result.equate(label, args.get(0));
    }

    private void align(List<Value> args) throws LineError {
        checkOneArg(args);

        switch (args.get(0)) {
        case Value.Number(var n):
            if (n == 1 || n == 2 || n == 4 || n == 8) {
                result.align(n);
            } else {
                throw new LineError("Invalid alignment size");
            }
            break;
        default:
            throw new LineError("Alignment size not a number");
        }
    }

    private void ascii(List<Value> args) throws LineError {
        checkOneArg(args);

        var arg = args.get(0);
        if (arg instanceof Value.StrLit) {
            result.addObject(arg);
        } else {
            result.addObject(new Value.LowByte(arg));
        }
    }

    private void block(List<Value> args) throws LineError {
        checkOneArg(args);

        switch (args.get(0)) {
        case Value.Number(var n):
            if (n < 0) {
                throw new LineError("Block size can not be negative");
            } else {
                result.addObject(new Value.Block(n));
            }
            break;
        default:
            throw new LineError("Block size not a number");
        }
    }

    private void byt(List<Value> args) throws LineError {
        checkOneArg(args);

        var arg = args.get(0);
        result.addObject(new Value.LowByte(arg));
    }

    private void export(List<Value> args) throws LineError {
        checkOneArg(args);

        var arg = args.get(0);
        if (arg instanceof Value.Symbol(var sym)) {
            result.export(sym);
        } else {
            throw new LineError("Not a symbol");
        }
    }

    private void org(List<Value> args) throws LineError {
        checkOneArg(args);

        switch (args.get(0)) {
        case Value.Number(var n):
            result.org(n);
            break;
        default:
            throw new LineError("Address not a number");
        }
    }

    private void section(List<Value> args) throws LineError {
        checkTwoArgs(args);

        var name = switch (args.get(0)) {
        case Value.StrLit(var s) -> s;
        default -> throw new LineError("Section name not a quoted string");
        };

        var flags = switch (args.get(1)) {
        case Value.StrLit(var s) -> s;
        default -> throw new LineError("Section flags not a quoted string");
        };

        result.section(name, flags, log);
    }

    private void word(List<Value> args) throws LineError {
        checkOneArg(args);

        var arg = args.get(0);
        if (arg instanceof Value.CharLit(var c)) {
            result.addObject(new Value.Number(c));
        } else {
            result.addObject(arg);
        }
    }

    private void op(String command, List<Value> args) throws LineError {
        String mode = "";

        if (args.size() == 1) {
            mode = "i";
        } else if (args.size() == 2) {
            if (args.get(1) instanceof Value.Symbol(var sym)) {
                mode = sym;
            } else {
                throw new LineError("Unrecognized mode");
            }
        } else if (args.size() > 2) {
            throw new LineError("Too many arguments");
        }

        var opcode = table.lookup(command, mode);
        if (opcode < 0) {
            throw new LineError("Unrecognized opcode: " + command);
        } else if (opcode >= 256) {
            // Prefix is in the high byte, and is emitted first
            result.addObject(new Value.LowByte(new Value.Number(opcode >> 8)));
        }
        result.addObject(new Value.LowByte(new Value.Number(opcode)));

        var op = table.getOp(opcode);
        if (op.hasOperand()) {
            var arg = args.get(0);
            if (arg instanceof Value.CharLit(var c)) {
                result.addObject(new Value.Number(c));
            } else {
                result.addObject(arg);
            }
        }
    }

    private void checkOneArg(List<Value> args) throws LineError {
        if (args.size() != 1) {
            throw new LineError("Expected one argument");
        }
    }

    private void checkTwoArgs(List<Value> args) throws LineError {
        if (args.size() != 2) {
            throw new LineError("Expected two arguments");
        }
    }
}
