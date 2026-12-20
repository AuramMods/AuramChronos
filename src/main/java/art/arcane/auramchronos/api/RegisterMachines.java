package art.arcane.auramchronos.api;

import net.minecraftforge.eventbus.api.Event;

public final class RegisterMachines extends Event {
    private final Machines machines;

    public RegisterMachines(Machines machines) { this.machines = machines; }
    public Machines machines() { return machines; }
}
