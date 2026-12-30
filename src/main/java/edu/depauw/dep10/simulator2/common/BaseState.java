package edu.depauw.dep10.simulator2.common;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import edu.depauw.dep10.simulator2.AbstractState;
import edu.depauw.dep10.simulator2.Fault;
import edu.depauw.dep10.simulator2.Operation;
import edu.depauw.dep10.simulator2.State;
import edu.depauw.dep10.simulator2.common.RegisterFile.ByteRegister;
import edu.depauw.dep10.simulator2.common.RegisterFile.FlagRegister;
import edu.depauw.dep10.simulator2.common.RegisterFile.WordRegister;
import edu.depauw.dep10.util.UByte;
import edu.depauw.dep10.util.Word;

/**
 * An implementation of {@link State} with memory-mapped I/O devices and a
 * register file.
 */
public class BaseState extends AbstractState implements State {
    protected final MemoryDevice memory;
    protected final List<Device> devices; // all mounted devices, to be ticked
    private final List<List<Device>> slices; // devices mounted in each 16-byte slice of the I/O page
    private static final List<Device> NO_DEVICES = List.of();
    protected final RegisterFile registerFile;
    private RegisterFile snapshot; // the registers as they were when saveRegisters was last called

    /**
     * Construct a {@link State} with the given memory and registers.
     * 
     * @param memory
     * @param registerFile
     */
    public BaseState(MemoryDevice memory, RegisterFile registerFile) {
        this.memory = memory;
        this.devices = new ArrayList<>();
        this.slices = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            slices.add(new ArrayList<>());
        }
        this.registerFile = registerFile;
    }

    /**
     * Add a {@link Device} to this state. Devices live in the I/O page, 0xFF00 to
     * 0xFFFF, which is divided into sixteen slices of 16 bytes each. The device is
     * mounted in the slice that contains the given address, and it is only asked
     * about addresses in that slice; every other address goes straight to memory.
     * Several devices may share a slice. The address does not have to be the first
     * one in the slice.
     * 
     * @param address an address in the slice where the device is mounted
     * @param device
     * @throws IllegalArgumentException if the address is not in the I/O page
     */
    public void mount(Word address, Device device) {
        if (!inIoPage(address)) {
            throw new IllegalArgumentException(
                    "Devices can only be mounted in the I/O page (0xFF00 to 0xFFFF): " + address);
        }

        slices.get(sliceOf(address)).add(device);
        devices.add(device);
    }

    /**
     * @return the memory that the next access goes to. This is the physical memory,
     *         unless a subclass puts something else (such as the MMU's view for user
     *         mode) in front of it.
     */
    protected MemoryDevice currentMemory() {
        return memory;
    }

    /**
     * @return true if the mounted devices can be reached by the next access; a
     *         subclass says no when the I/O page is closed to the current mode
     */
    protected boolean devicesVisible() {
        return true;
    }

    private static boolean inIoPage(Word address) {
        return (address.value() >> 8) == 0xFF;
    }

    private static int sliceOf(Word address) {
        return (address.value() >> 4) & 0xF;
    }

    /**
     * @param address
     * @return the devices that might handle the given address: those mounted in its
     *         slice of the I/O page, or none for any other address
     */
    protected List<Device> devicesAt(Word address) {
        if (inIoPage(address) && devicesVisible()) {
            return slices.get(sliceOf(address));
        } else {
            return NO_DEVICES;
        }
    }

    @Override
    public UByte peekB(Word address) {
        for (var device : devicesAt(address)) {
            if (device.canReadB(address) || device.canWriteB(address)) {
                return UByte.of(0); // never touch a device just to look at it
            }
        }

        return memory.peekB(address);
    }

    @Override
    public UByte fetchB(Word address) throws Fault {
        for (var device : devicesAt(address)) {
            if (device.canFetchB(address)) {
                return device.fetchB(address);
            }
        }

        return currentMemory().fetchB(address);
    }

    @Override
    public UByte readB(Word address) throws Fault {
        for (var device : devicesAt(address)) {
            if (device.canReadB(address)) {
                return device.readB(address);
            }
        }

        return currentMemory().readB(address);
    }

    @Override
    public void writeB(Word address, UByte value) throws Fault {
        var handled = false;
        for (var device : devicesAt(address)) {
            if (device.canWriteB(address)) {
                device.writeB(address, value);
                handled = true;
            }
        }
        if (handled) {
            return; // a device register, so memory is not written
        }

        currentMemory().writeB(address, value);
    }

    @Override
    public Word fetchW(Word address) throws Fault {
        for (var device : devicesAt(address)) {
            if (device.canFetchW(address)) {
                return device.fetchW(address);
            }
        }

        return currentMemory().fetchW(address);
    }

    @Override
    public Word readW(Word address) throws Fault {
        for (var device : devicesAt(address)) {
            if (device.canReadW(address)) {
                return device.readW(address);
            }
        }

        return currentMemory().readW(address);
    }

    @Override
    public void writeW(Word address, Word value) throws Fault {
        var handled = false;
        for (var device : devicesAt(address)) {
            if (device.canWriteW(address)) {
                device.writeW(address, value);
                handled = true;
            }
        }
        if (handled) {
            return; // a device register, so memory is not written
        }

        // Note that writing a word across two adjacent devices will go to memory...
        currentMemory().writeW(address, value);
    }

    @Override
    public UByte get(ByteRegister register) {
        return registerFile.get(register);
    }

    @Override
    public void put(ByteRegister register, UByte value) {
        registerFile.put(register, value);
    }

    @Override
    public Word get(WordRegister register) {
        return registerFile.get(register);
    }

    @Override
    public void put(WordRegister register, Word value) {
        registerFile.put(register, value);
    }

    @Override
    public boolean get(FlagRegister flag) {
        return registerFile.get(flag);
    }

    @Override
    public void put(FlagRegister flag, boolean value) {
        registerFile.put(flag, value);
    }

    /**
     * Remember the registers as they are now, so that {@link #restoreRegisters()}
     * can put them back.
     */
    public void saveRegisters() {
        snapshot = registerFile.copy();
    }

    /**
     * Put the registers back as they were at the last {@link #saveRegisters()},
     * without recording anything for the debugger. Does nothing if they were never
     * saved.
     */
    public void restoreRegisters() {
        if (snapshot != null) {
            registerFile.restore(snapshot);
        }
    }

    @Override
    public void tick() {
        registerFile.tick(this);
        memory.tick(this);
        for (var device : devices) {
            device.tick(this);
        }
    }

    @Override
    public void perform(Operation op) throws Fault {
        op.execute(this);
    }

    @Override
    public void dump(String fileName) {
        try (var dumpOut = new FileOutputStream(fileName)) {
            var mem = memory.dumpBytes();
            dumpOut.write(mem);
        } catch (IOException e) {
            // TODO log this?
            System.err.println("Error writing memory dump: " + e.getMessage());
        }
    }

    /**
     * Ask the devices, in the order they were mounted, whether any of them is
     * requesting an interrupt. Nothing is queued: a device keeps requesting until
     * it clears its own request.
     * 
     * @return the first interrupt that a device is requesting, or empty if none is
     */
    public Optional<Interrupt> pollInterrupt() {
        for (var device : devices) {
            var request = device.interruptRequest();
            if (request.isPresent()) {
                return request;
            }
        }

        return Optional.empty();
    }
}
