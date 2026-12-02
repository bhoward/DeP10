package edu.depauw.dep10.oldsimulator;


import edu.depauw.dep10.oldop.Operation;
import edu.depauw.dep10.util.Word;

public interface Controller {
    boolean perform(Operation op, State s, Word pc);
    
    void end();
    
    void pause();
    
    boolean isEnded();
    
    boolean isPaused();


    
}
