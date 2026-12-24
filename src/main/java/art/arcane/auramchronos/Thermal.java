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
import cofh.lib.api.fluid.IFluidStackHolder;
import cofh.lib.api.inventory.IItemStackHolder;
import cofh.lib.util.Utils;
import cofh.core.util.helpers.FluidHelper;
import cofh.core.util.helpers.ItemHelper;
import cofh.thermal.lib.util.managers.CatalyzedRecipeManager;
import cofh.thermal.lib.util.managers.IRecipeManager;
import cofh.thermal.lib.util.recipes.IMachineInventory;
import cofh.thermal.lib.util.recipes.MachineProperties;
import cofh.thermal.lib.util.recipes.internal.BaseMachineRecipe;
import cofh.thermal.lib.util.recipes.internal.IMachineRecipe;
import cofh.thermal.lib.util.recipes.internal.IRecipeCatalyst;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        Desk auramchronos$desk();
        boolean auramchronos$forgivesSecondary();
        void auramchronos$adopt(IMachineRecipe recipe, IRecipeCatalyst catalyst);
        boolean auramchronos$continues();
    }

    /** One machine's current plan and what it is waiting to find out. */
    public static final class Desk {
        private Plan plan;
        // What each output slot held when it was last compared, and which products may join it.
        private List<ItemStack> products;
        private ItemStack[] stacks;
        private FluidStack[] fluids;
        private int[] slots, tanks;
        // The engine runs this machine. Its own ticker is not in charge.
        private boolean managed;
        // A start was due before the plan was known, a check just failed, or the inputs changed kind during a run.
        private boolean due, failed, changed;

        private void take(Plan found) {
            plan = found;
            products = found.items;
            stacks = null;
        }

        // Another machine may already have had the same question answered.
        private boolean covers(Station machine) {
            if (plan != null && plan.asked.current() && plan.asked.matches(machine)) return true;
            var known = shelf().get(Kinds.of(machine));
            if (known == null) return false;
            take(known);
            return true;
        }

        // A worker compared items and tags. The server confirms a pairing against the live stack once.
        private boolean joins(int slot, ItemStack live, int output) {
            if (stacks[slot] != live) {
                stacks[slot] = live;
                int pairs = same(live, plan.asked.outputs.get(slot)) ? plan.slots[slot] : -1;
                slots[slot] = 0;
                for (int index = 0; index < products.size(); index++)
                    if ((pairs >> index & 1) != 0 && ItemHelper.itemsEqualWithTags(live, products.get(index))) slots[slot] |= 1 << index;
            }
            return (slots[slot] >> output & 1) != 0
                    && (live.getTag() == null || ItemHelper.itemsEqualWithTags(live, products.get(output)));
        }

        private boolean joins(int tank, FluidStack live, int output) {
            if (fluids[tank] != live) {
                fluids[tank] = live;
                int pairs = same(live, plan.asked.outputTanks.get(tank)) ? plan.tanks[tank] : -1;
                tanks[tank] = 0;
                for (int index = 0; index < plan.fluids.size(); index++)
                    if ((pairs >> index & 1) != 0 && FluidHelper.fluidsEqual(live, plan.fluids.get(index))) tanks[tank] |= 1 << index;
            }
            return (tanks[tank] >> output & 1) != 0;
        }

        /** Thermal's own capacity rule. The pairings are known, so only counts are left to compare. */
        private boolean fits(Station machine) {
            var slots = items(machine).getOutputSlots();
            var tanks = tanks(machine).getOutputTanks();
            if (products == null) products = plan.recipe.getOutputItems((IMachineInventory) machine);
            if (stacks == null) {
                stacks = new ItemStack[slots.size()];
                this.slots = new int[slots.size()];
                fluids = new FluidStack[tanks.size()];
                this.tanks = new int[tanks.size()];
            }
            int used = 0;
            for (int output = 0; output < products.size(); output++) {
                int place = -1;
                for (int slot = 0; slot < slots.size() && place < 0; slot++) {
                    var live = slots.get(slot).getItemStack();
                    if ((used >> slot & 1) == 0 && !live.isEmpty() && live.getCount() < live.getMaxStackSize() && joins(slot, live, output)) place = slot;
                }
                for (int slot = 0; slot < slots.size() && place < 0; slot++)
                    if ((used >> slot & 1) == 0 && slots.get(slot).isEmpty()) place = slot;
                if (place >= 0) used |= 1 << place;
                else if (output == 0 || !machine.auramchronos$forgivesSecondary()) return false;
            }
            used = 0;
            for (int output = 0; output < plan.fluids.size(); output++) {
                int place = -1;
                for (int tank = 0; tank < tanks.size() && place < 0; tank++) {
                    var storage = tanks.get(tank);
                    if ((used >> tank & 1) == 0 && !storage.isEmpty() && storage.getSpace() >= plan.fluids.get(output).getAmount()
                            && joins(tank, storage.getFluidStack(), output)) place = tank;
                }
                for (int tank = 0; tank < tanks.size() && place < 0; tank++)
                    if ((used >> tank & 1) == 0 && tanks.get(tank).isEmpty()) place = tank;
                if (place < 0) return false;
                used |= 1 << place;
            }
            return true;
        }
    }

    private static final int SHELVED = 8192;
    // Answers for plain inputs, shared by every machine of a type until recipes reload.
    private static final Map<Kinds, Plan> SHELF = new java.util.LinkedHashMap<>(256, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Kinds, Plan> eldest) { return size() > SHELVED; }
    };

    // Thermal rewrites its recipe tables in place, and in singleplayer the client's thread does it too. Workers read them
    // under the lock. A question remembers which tables it was asked about.
    private static final java.util.concurrent.locks.ReentrantReadWriteLock TABLES = new java.util.concurrent.locks.ReentrantReadWriteLock();
    private static volatile int edition;
    private static int shelved;

    /** Runs Thermal's own rebuild of its recipe tables. Every plan made before it is out of date. */
    public static void rebuild(Runnable original) {
        TABLES.writeLock().lock();
        try {
            edition++;
            original.run();
        } finally {
            TABLES.writeLock().unlock();
        }
    }

    private static Map<Kinds, Plan> shelf() {
        if (shelved != edition) {
            SHELF.clear();
            shelved = edition;
        }
        return SHELF;
    }

    /** The plain items and fluids in a machine's inputs. Anything with tags is asked about separately. */
    private record Kinds(Class<?> machine, List<Object> inputs) {
        static Kinds of(Station machine) { return of(machine.getClass(), items(machine).getInputSlots(), tanks(machine).getInputTanks()); }

        static Kinds of(Class<?> machine, List<? extends IItemStackHolder> slots, List<? extends IFluidStackHolder> tanks) {
            var kinds = new Object[slots.size() + tanks.size()];
            int index = 0;
            for (var slot : slots) {
                var stack = slot.getItemStack();
                if (!stack.isEmpty() && stack.getTag() != null) return null;
                kinds[index++] = stack.isEmpty() ? net.minecraft.world.item.Items.AIR : stack.getItem();
            }
            for (var tank : tanks) {
                var fluid = tank.getFluidStack();
                if (!fluid.isEmpty() && fluid.getTag() != null) return null;
                kinds[index++] = fluid.isEmpty() ? net.minecraft.world.level.material.Fluids.EMPTY : fluid.getFluid();
            }
            return new Kinds(machine, java.util.Arrays.asList(kinds));
        }
    }

    private static ManagedItemInv items(Station machine) { return (ManagedItemInv) machine.getItemInv(); }
    private static ManagedTankInv tanks(Station machine) { return (ManagedTankInv) machine.getTankInv(); }

    // Private stacks a worker may read. Untagged kinds are shared, so an ordinary factory copies almost nothing.
    private static final Map<Item, ItemStack> KINDS = new java.util.IdentityHashMap<>();

    private static ItemStack kind(ItemStack live) {
        if (live.isEmpty()) return ItemStack.EMPTY;
        if (live.getTag() != null) return live.copyWithCount(1);
        return KINDS.computeIfAbsent(live.getItem(), item -> {
            var kind = new ItemStack(item);
            kind.setTag(null);
            return kind;
        });
    }

    private static boolean same(ItemStack live, ItemStack kind) {
        return live == kind || live.getItem() == kind.getItem() && live.isEmpty() == kind.isEmpty() && Objects.equals(live.getTag(), kind.getTag());
    }

    private static boolean same(FluidStack live, FluidStack kind) {
        return live.isEmpty() ? kind.isEmpty() : live.getFluid() == kind.getFluid() && Objects.equals(live.getTag(), kind.getTag());
    }

    private record Slot(ItemStack getItemStack, int getCount) implements IItemStackHolder {
        public boolean isEmpty() { return getItemStack.isEmpty(); }
        public boolean isFull() { return getCount >= getItemStack.getMaxStackSize(); }
    }
    private record Tank(FluidStack getFluidStack, int getAmount) implements IFluidStackHolder {
        public boolean isEmpty() { return getFluidStack.isEmpty(); }
    }

    /** What the search depends on: the kinds of input, and what already sits in the output. */
    record Question(int edition, IRecipeManager manager, List<Slot> inputSlots, List<Tank> inputTanks, List<ItemStack> outputs,
                    List<FluidStack> outputTanks) implements IMachineInventory {
        private static final MachineProperties PLAIN = new MachineProperties();
        public MachineProperties getMachineProperties() { return PLAIN; }
        private boolean current() { return edition == Thermal.edition; }

        private boolean matches(Station machine) {
            var slots = items(machine).getInputSlots();
            for (int index = 0; index < slots.size(); index++)
                if (!same(slots.get(index).getItemStack(), inputSlots.get(index).getItemStack)) return false;
            var tanks = tanks(machine).getInputTanks();
            for (int index = 0; index < tanks.size(); index++)
                if (!same(tanks.get(index).getFluidStack(), inputTanks.get(index).getFluidStack)) return false;
            return true;
        }
    }

    /**
     * The recipe a worker found, and which products may join what each output slot already holds. The items are null
     * when the recipe builds them from its input.
     */
    record Plan(Question asked, IMachineRecipe recipe, IRecipeCatalyst catalyst, List<ItemStack> items, List<FluidStack> fluids,
                int[] slots, int[] tanks) {}

    private static final ClassValue<Boolean> FIXED_OUTPUT = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("getOutputItems", IMachineInventory.class).getDeclaringClass() == BaseMachineRecipe.class;
            } catch (NoSuchMethodException missing) {
                return false;
            }
        }
    };

    // The heavy part. It runs Thermal's own lookup on private copies, on a worker unless the pool is inline.
    private static Plan search(Question question) {
        TABLES.readLock().lock();
        try {
            return look(question);
        } finally {
            TABLES.readLock().unlock();
        }
    }

    private static Plan look(Question question) {
        var recipe = question.manager.getRecipe(question);
        var catalyst = question.manager instanceof CatalyzedRecipeManager catalysts
                ? catalysts.getCatalyst(question.inputSlots.get(question.inputSlots.size() - 1)) : null;
        int[] slots = new int[question.outputs.size()], tanks = new int[question.outputTanks.size()];
        // A recipe that builds its output copies stacks, which runs mod callbacks. The server does that when it adopts the plan.
        List<ItemStack> items = recipe == null ? List.of() : FIXED_OUTPUT.get(recipe.getClass()) ? recipe.getOutputItems(question) : null;
        List<FluidStack> fluids = recipe == null ? List.of() : recipe.getOutputFluids(question);
        if (items == null) java.util.Arrays.fill(slots, -1);
        else for (int slot = 0; slot < slots.length; slot++) for (int output = 0; output < items.size(); output++)
            if (same(items.get(output), question.outputs.get(slot))) slots[slot] |= 1 << output;
        for (int tank = 0; tank < tanks.length; tank++) for (int output = 0; output < fluids.size(); output++)
            if (same(fluids.get(output), question.outputTanks.get(tank))) tanks[tank] |= 1 << output;
        return new Plan(question, recipe, catalyst, items, fluids, slots, tanks);
    }

    /** Answers Thermal's recipe lookup from the plan. An unknown input leaves the run alone until a worker has looked. */
    public static boolean recipe(Station machine, java.util.function.BooleanSupplier original) {
        var desk = machine.auramchronos$desk();
        if (!desk.managed) return original.getAsBoolean();
        if (!desk.covers(machine)) {
            desk.changed = true;
            return machine.auramchronos$active();
        }
        machine.auramchronos$adopt(desk.plan.recipe, desk.plan.catalyst);
        return desk.plan.recipe != null;
    }

    public static boolean fits(Station machine, java.util.function.BooleanSupplier original) {
        var desk = machine.auramchronos$desk();
        if (!desk.managed) return original.getAsBoolean();
        return !desk.covers(machine) ? machine.auramchronos$active() : desk.plan.recipe != null && desk.fits(machine);
    }

    /** The machine's own ticker takes over. It settles anything a worker had not looked at yet. */
    public static void handoff(Station machine) {
        var desk = machine.auramchronos$desk();
        if (!desk.managed) return;
        boolean unsettled = desk.changed && machine.auramchronos$active();
        desk.managed = desk.due = desk.failed = desk.changed = false;
        if (unsettled && !machine.auramchronos$continues()) machine.auramchronos$stop();
    }

    public static IRecipeCatalyst catalyst(Object inventory, java.util.function.Supplier<IRecipeCatalyst> original) {
        return inventory instanceof Station machine && machine.auramchronos$desk().managed && machine.auramchronos$desk().plan != null
                ? machine.auramchronos$desk().plan.catalyst : original.get();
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
    private static Buffered cycle(Station machine) {
        return new Buffered(machine.auramchronos$remaining(), machine.auramchronos$rate(), machine.getEnergyStorage().getEnergyStored());
    }

    private static final class PortBinding implements Machines.Fields<Station, Question, Plan> {
        private final Class<Station> type;
        private final IRecipeManager manager;
        @SuppressWarnings("unchecked") PortBinding(Class<? extends Station> type, IRecipeManager manager) {
            this.type = (Class<Station>) type;
            this.manager = manager;
        }
        public Class<Station> type() { return type; }
        public Traits hooks() { return HOOKS; }
        public String reject(Station machine) {
            return machine.getEnergyStorage().isCreative() || machine.auramchronos$rate() <= 0 ? "non-metered-supply" : null;
        }
        public Question read(Station machine) {
            var inputs = new ArrayList<Slot>();
            for (var slot : items(machine).getInputSlots()) inputs.add(new Slot(kind(slot.getItemStack()), slot.getCount()));
            var fluids = new ArrayList<Tank>();
            for (var tank : tanks(machine).getInputTanks()) fluids.add(new Tank(tank.getFluidStack().copy(), tank.getAmount()));
            var outputs = new ArrayList<ItemStack>();
            for (var slot : items(machine).getOutputSlots()) outputs.add(kind(slot.getItemStack()));
            var results = new ArrayList<FluidStack>();
            for (var tank : tanks(machine).getOutputTanks()) results.add(tank.getFluidStack().copy());
            return new Question(edition, manager, inputs, fluids, outputs, results);
        }
        public boolean holds(Station machine, Question asked, boolean untouched) {
            // A slot can be written without a word to the machine, so what it holds now is all that counts.
            return asked.current() && asked.matches(machine);
        }
        public Interval commit(Station machine, Plan plan) {
            machine.auramchronos$desk().take(plan);
            // Filed under what was asked. Every machine of this type will rely on it.
            var kinds = Kinds.of(machine.getClass(), plan.asked.inputSlots, plan.asked.inputTanks);
            if (kinds != null && plan.asked.current()) shelf().put(kinds, plan);
            var next = step(machine);
            return next == null ? Interval.Rest.NEXT_TURN : next;
        }

        public Interval step(Station machine) {
            var desk = machine.auramchronos$desk();
            desk.managed = true;
            boolean active = machine.auramchronos$active(), overdue = desk.due;
            desk.due = desk.failed = false;
            var event = ThermalStep.next(new ThermalStep.State(active, !active && machine.redstoneControl().getState(), Utils.timeCheck(),
                    overdue || Utils.timeCheckQuarter(), cycle(machine)));
            boolean previous = active;
            if (active && (desk.changed || event == ThermalStep.FINISH)) {
                if (!desk.covers(machine)) return null;
                // Thermal stops a run when its inputs turn into another recipe. The answer to that has only now arrived.
                if (desk.changed && !machine.auramchronos$continues()) {
                    machine.auramchronos$stop();
                    event = ThermalStep.WAIT;
                }
            }
            desk.changed = false;
            return run(machine, desk, event, previous);
        }

        // Thermal looks for a recipe only when it has the energy for a turn. Empty inputs never match one.
        private static boolean searches(Station machine) {
            if (machine.getEnergyStorage().getEnergyStored() - machine.auramchronos$remaining() < machine.auramchronos$rate()) return false;
            for (var slot : items(machine).getInputSlots()) if (!slot.isEmpty()) return true;
            for (var tank : tanks(machine).getInputTanks()) if (!tank.isEmpty()) return true;
            return false;
        }

        private static boolean begins(Station machine, Desk desk) {
            if (!searches(machine)) return false;
            desk.due = !desk.covers(machine);
            return !desk.due && machine.auramchronos$start();
        }
        private void spend(Station machine) {
            if (machine.auramchronos$remaining() <= 0) return;
            int amount = machine.auramchronos$rate();
            machine.getEnergyStorage().modify(-amount);
            machine.auramchronos$advance(amount);
        }
        private Interval run(Station machine, Desk desk, ThermalStep event, boolean previous) {
            switch (event) {
                case WAIT -> {}
                case TRANSFER -> machine.auramchronos$transfer();
                case CHECK, IMPORT_AND_CHECK -> {
                    if (event == ThermalStep.IMPORT_AND_CHECK) machine.auramchronos$transfer();
                    if (begins(machine, desk)) {
                        spend(machine);
                        machine.auramchronos$active(true);
                    } else desk.failed = !desk.due;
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
                    if (!machine.redstoneControl().getState() || !begins(machine, desk)) {
                        machine.getEnergyStorage().modify(-machine.auramchronos$remaining());
                        machine.auramchronos$stop();
                        desk.failed = !desk.due;
                    }
                }
            }
            machine.auramchronos$update(previous);
            if (desk.due) return null;
            if (machine.auramchronos$charging()) return Interval.Rest.NEXT_TURN;
            long signal = machine.auramchronos$signalDue();
            if (!machine.auramchronos$active()) return signal == Long.MAX_VALUE ? Interval.Rest.UNTIL_INPUT : new Interval.AtTime(signal);
            if (signal != Long.MAX_VALUE) return Interval.Rest.NEXT_TURN;
            var run = cycle(machine);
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
            // Nothing it watches has changed since the check failed, so checking again on a clock cannot help.
            if (machine.auramchronos$desk().failed || machine.getEnergyStorage().getEnergyStored() < machine.auramchronos$rate()) return;
            var items = (ManagedItemInv) machine.getItemInv();
            if (items.getInputSlots().stream().anyMatch(slot -> !slot.isEmpty())
                    || tanks.getInputTanks().stream().anyMatch(tank -> !tank.isEmpty())) pulses.get().recipes.watch(handle);
        }
    }

    private static IRecipeManager manager(String variant) throws ReflectiveOperationException {
        return (IRecipeManager) Class.forName("cofh.thermal.core.util.managers.machine." + variant + "RecipeManager")
                .getMethod("instance").invoke(null);
    }

    static void register(Machines machines) {
        var family = new Family<>("thermal-process", Question.class, Plan.class, HOOKS, Thermal::search, Pace.PATIENT);
        for (String variant : List.of("Furnace", "Press", "Pulverizer", "Smelter", "Sawmill", "Insolator", "Centrifuge",
                "Pyrolyzer", "Crucible", "Chiller", "Refinery", "Bottler", "Brewer", "Crystallizer")) {
            String name = "cofh.thermal.expansion.common.block.entity.machine.Machine" + variant + "BlockEntity";
            try {
                var type = Class.forName(name, false, Thermal.class.getClassLoader()).asSubclass(Station.class);
                machines.register(SCHEMA, Machines.block("thermal:machine_" + variant.toLowerCase(Locale.ROOT)),
                        Machines.Source.ADAPTED, family, new PortBinding(type, manager(variant)));
            } catch (ReflectiveOperationException | ClassCastException missing) {
                com.mojang.logging.LogUtils.getLogger().warn("No Thermal binding for {}", name, missing);
            }
        }
    }
}
