package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Buffered;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import cofh.core.util.control.RedstoneControlModule;
import cofh.core.util.control.TransferControlModule;
import cofh.lib.common.energy.EnergyStorageCoFH;
import cofh.lib.common.fluid.ManagedTankInv;
import cofh.lib.common.fluid.SimpleTankInv;
import cofh.lib.common.inventory.ItemStorageCoFH;
import cofh.lib.common.inventory.ManagedItemInv;
import cofh.lib.common.inventory.SimpleItemInv;
import cofh.lib.util.Utils;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Thermal {
    private Thermal() {}

    public interface Watchable { void auramchronos$bind(Interval.Handle handle); }
    public interface Stamp { long auramchronos$mark(); }
    public interface Cell extends Watchable { void auramchronos$spend(int amount); }
    public interface Station {
        EnergyStorageCoFH getEnergyStorage();
        SimpleItemInv getItemInv();
        SimpleTankInv getTankInv();
        ItemStorageCoFH getSlot(int index);
        int invSize();
        int getScaledProgress(int scale);
        TransferControlModule transferControl();
        RedstoneControlModule redstoneControl();
        boolean auramchronos$active();
        void auramchronos$active(boolean value);
        boolean auramchronos$charging();
        long auramchronos$signalDue();
        int auramchronos$remaining();
        int auramchronos$rate();
        void auramchronos$advance(int amount);
        void auramchronos$transfer();
        boolean auramchronos$start();
        void auramchronos$finish();
        void auramchronos$stop();
        void auramchronos$update(boolean previous);
    }

    private record Cadence(Inputs.Changes recipes, Inputs.Changes transport) {}
    private static final ThreadLocal<Cadence> pulses = ThreadLocal.withInitial(() -> new Cadence(new Inputs.Changes(), new Inputs.Changes()));
    public static void pulse() {
        if (Utils.timeCheckQuarter()) pulses.get().recipes.publish();
        if (Utils.timeCheck()) pulses.get().transport.publish();
    }

    private static final Traits HOOKS = new Traits(Clock.ELIGIBLE_CALL, Set.of(
            new Port("energy", Direction.BOTH, Scope.LOCAL), new Port("items", Direction.BOTH, Scope.NEIGHBOR),
            new Port("fluids", Direction.BOTH, Scope.NEIGHBOR), new Port("cadence", Direction.READ, Scope.GLOBAL)),
            Set.of("capability", "menu", "serialization", "control"),
            Set.of(Effect.WRITE_COUNTER, Effect.INVENTORY, Effect.EVENT, Effect.SIGNAL, Effect.RNG),
            Set.of(Wake.DEADLINE, Wake.INPUT, Wake.OUTPUT, Wake.RELOAD, Wake.REMOVE),
            Set.of(Stop.FUEL, Stop.CALLBACK, Stop.RNG, Stop.COMPLETION));
    record State(boolean active, boolean permitted, boolean transfer, boolean recipe, Buffered run) {}
    enum Event { WAIT, TRANSFER, CHECK, IMPORT_AND_CHECK, CONSUME, FINISH, EXHAUST }
    static Event event(State state) {
        if (state.active) {
            var run = state.run;
            if (run.remaining() <= run.rate()) return Event.FINISH;
            return run.stored() - run.rate() < run.rate() ? Event.EXHAUST : Event.CONSUME;
        }
        if (!state.permitted) return Event.WAIT;
        if (state.recipe) return state.transfer ? Event.IMPORT_AND_CHECK : Event.CHECK;
        return state.transfer ? Event.TRANSFER : Event.WAIT;
    }

    private static Buffered run(Station machine) {
        return new Buffered(machine.auramchronos$remaining(), machine.auramchronos$rate(), machine.getEnergyStorage().getEnergyStored());
    }

    private static final class PortBinding implements Machines.Fields<Station, State, Event> {
        private final Class<Station> type;
        private final boolean localRecipe;
        @SuppressWarnings("unchecked") PortBinding(Class<? extends Station> type, boolean localRecipe) {
            this.type = (Class<Station>) type;
            this.localRecipe = localRecipe;
        }
        public Class<Station> type() { return type; }
        public Traits hooks() { return HOOKS; }
        public String reject(Station machine) {
            return machine.getEnergyStorage().isCreative() || machine.auramchronos$rate() <= 0 ? "non-metered-supply" : null;
        }
        public State read(Station machine) {
            boolean active = machine.auramchronos$active();
            return new State(active, !active && machine.redstoneControl().getState(), Utils.timeCheck(), Utils.timeCheckQuarter(), run(machine));
        }
        private void spend(Station machine) {
            if (machine.auramchronos$remaining() <= 0) return;
            int amount = machine.auramchronos$rate();
            machine.getEnergyStorage().modify(-amount);
            machine.auramchronos$advance(amount);
        }
        public Interval commit(Station machine, Event event) {
            boolean previous = machine.auramchronos$active();
            switch (event) {
                case WAIT -> {}
                case TRANSFER -> machine.auramchronos$transfer();
                case CHECK, IMPORT_AND_CHECK -> {
                    if (event == Event.IMPORT_AND_CHECK) machine.auramchronos$transfer();
                    if (machine.auramchronos$start()) {
                        spend(machine);
                        machine.auramchronos$active(true);
                    }
                }
                case CONSUME -> spend(machine);
                case EXHAUST -> {
                    spend(machine);
                    machine.auramchronos$stop();
                }
                case FINISH -> {
                    spend(machine);
                    machine.auramchronos$finish();
                    machine.auramchronos$transfer();
                    if (!machine.redstoneControl().getState() || !machine.auramchronos$start()) {
                        machine.getEnergyStorage().modify(-machine.auramchronos$remaining());
                        machine.auramchronos$stop();
                    }
                }
            }
            machine.auramchronos$update(previous);
            if (machine.auramchronos$charging()) return Interval.Rest.NEXT_TURN;
            long signal = machine.auramchronos$signalDue();
            if (!machine.auramchronos$active()) return signal == Long.MAX_VALUE ? Interval.Rest.UNTIL_INPUT : new Interval.AtTime(signal);
            if (signal != Long.MAX_VALUE) return Interval.Rest.NEXT_TURN;
            var run = run(machine);
            var cell = (Cell) machine.getEnergyStorage();
            return run.untilBoundary(spent -> {
                cell.auramchronos$spend(spent);
                machine.auramchronos$advance(spent);
            });
        }

        public void subscribe(Station machine, Interval.Handle handle) {
            ((Cell) machine.getEnergyStorage()).auramchronos$bind(handle);
            for (int index = 0; index < machine.invSize(); index++) {
                var slot = machine.getSlot(index);
                ((Watchable) slot).auramchronos$bind(handle);
                Inputs.watch(slot.getItemStack(), handle);
            }
            var tanks = (ManagedTankInv) machine.getTankInv();
            for (int index = 0; index < tanks.getTanks(); index++) {
                var tank = tanks.getTank(index);
                ((Watchable) tank).auramchronos$bind(handle);
                Inputs.watch(tank.getFluidStack(), handle);
            }
            if (machine.auramchronos$active() || !machine.redstoneControl().getState()) return;
            if (machine.transferControl().getTransferIn() || machine.transferControl().getTransferOut())
                pulses.get().transport.watch(handle);
            if (localRecipe && Utils.timeCheckQuarter()) return;
            if (machine.getEnergyStorage().getEnergyStored() < machine.auramchronos$rate()) return;
            var items = (ManagedItemInv) machine.getItemInv();
            if (items.getInputSlots().stream().anyMatch(slot -> !slot.isEmpty())
                    || tanks.getInputTanks().stream().anyMatch(tank -> !tank.isEmpty())) pulses.get().recipes.watch(handle);
        }
    }

    static void register(Machines machines) {
        var family = new Family<>("thermal-process", State.class, Event.class, HOOKS, Thermal::event);
        for (String variant : List.of("Furnace", "Press", "Pulverizer", "Smelter", "Sawmill", "Insolator", "Centrifuge",
                "Pyrolyzer", "Crucible", "Chiller", "Refinery", "Bottler", "Brewer", "Crystallizer")) {
            String name = "cofh.thermal.expansion.common.block.entity.machine.Machine" + variant + "BlockEntity";
            try {
                var type = Class.forName(name, false, Thermal.class.getClassLoader()).asSubclass(Station.class);
                machines.register(SCHEMA, Machines.block("thermal:machine_" + variant.toLowerCase(Locale.ROOT)),
                        Machines.Source.ADAPTED, family, new PortBinding(type, variant.equals("Press")));
            } catch (ClassNotFoundException | ClassCastException missing) {
                com.mojang.logging.LogUtils.getLogger().warn("No Thermal binding for {}", name, missing);
            }
        }
    }
}
