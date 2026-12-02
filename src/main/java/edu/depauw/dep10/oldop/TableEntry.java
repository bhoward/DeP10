package edu.depauw.dep10.oldop;

import edu.depauw.dep10.oldsimulator.Controller;
import edu.depauw.dep10.oldsimulator.State;
import edu.depauw.dep10.util.Word;

public sealed interface TableEntry permits Operation, Operation.Prefix {
    void perform(State s, Word pc, Controller control);
}
