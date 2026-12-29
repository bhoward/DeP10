package edu.depauw.dep10.simulator2;

/**
 * Handles the "running" and "stopped" flags of a {@link State}.
 */
public abstract class AbstractState implements State {
    private enum RunState { INIT, RUNNING, PAUSED, STOPPED }
    
    private RunState runState;

    public AbstractState() {
        this.runState = RunState.INIT;
    }

    @Override
    public boolean isRunning() {
        return runState == RunState.RUNNING;
    }
    
    @Override
    public boolean isPaused() {
        return runState == RunState.PAUSED;
    }

    @Override
    public boolean isStopped() {
        return runState == RunState.STOPPED;
    }

    @Override
    public void run() {
        runState = RunState.RUNNING;
    }

    @Override
    public void pause() {
        runState = RunState.PAUSED;
    }

    @Override
    public void resume() {
        if (runState != RunState.STOPPED) {
            runState = RunState.RUNNING;
        }
    }

    @Override
    public void stop() {
        runState = RunState.STOPPED;
    }
}
