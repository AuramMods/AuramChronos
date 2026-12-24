package art.arcane.auramchronos;

import appeng.api.behaviors.StackTransferContext;
import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.me.storage.ExternalStorageFacade;
import appeng.parts.automation.HandlerStrategy;
import appeng.parts.automation.IOBusPart;
import appeng.util.prioritylist.IPartitionList;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.PredictionLane;
import com.google.common.primitives.Ints;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.wrapper.InvWrapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import static art.arcane.auramchronos.api.Operations.*;

/**
 * Chooses what AE2 import and export buses move, on workers. AE2 still decides when a bus runs, and still checks
 * permission, storage, power and every transfer itself. It is only spared looking through slots that cannot matter.
 */
public final class Buses {
    private static final Key TRANSFER = new Key(Kind.SERVICE, "ae2:io_bus", "transfer");
    private static final Traits HOOKS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("neighbor", Direction.BOTH, Scope.NEIGHBOR), new Port("grid", Direction.BOTH, Scope.NETWORK)),
            Set.of("part", "filter", "endpoint"), Set.of(Effect.INVENTORY, Effect.EVENT),
            Set.of(Wake.DEADLINE, Wake.INPUT, Wake.RELINK, Wake.REMOVE), Set.of(Stop.CONFLICT, Stop.CALLBACK));
    private static final Family<Question, Plan> FAMILY = new Family<>("grid-transfer", Question.class, Plan.class, HOOKS, Buses::choose, Pace.PATIENT);
    private static final PredictionLane.Source SOURCE = new PredictionLane.Source("grid-transfer", PredictionLane.Purpose.LIVE);
    private static final int FAILURE_LIMIT = 3;
    /** Every slot a plan names is checked when it is used, so a plan serves several visits. Something new in the neighbor is noticed this late at worst. */
    private static final int LASTS = 20;

    /** One storage strategy: one kind of thing moving through one face of one neighbor. */
    public interface Reach {
        Object auramchronos$neighbor();
        HandlerStrategy<?, ?> auramchronos$handling();
        Mirror auramchronos$mirror();
    }
    public interface Strategies { List<?> auramchronos$strategies(); }
    public interface Bus {
        Errand auramchronos$errand();
        FuzzyMode auramchronos$fuzzy();
        /** Null for a bus from another mod that moves things its own way. */
        default Object auramchronos$strategy() { return null; }
        IPartitionList auramchronos$filter();
        boolean auramchronos$inverted();
        int auramchronos$slots();
        default boolean auramchronos$imports() { return false; }
    }
    public interface Schedule {
        /** Runs this device again on the current turn without changing how often AE2 visits it. */
        void auramchronos$again(IGridNode node);
        /** Turns until AE2 visits this device next. */
        int auramchronos$turns(IGridNode node);
    }

    /** What one bus has been told, and what it is waiting for. None of it is saved. */
    public static final class Errand {
        private Plan plan, using;
        private int planned;
        // What an export is set to send, and the settings it was read from.
        private AEKey[] wanted;
        private long revision;
        private boolean pending, waiting, missed, moved, retried;
        private int failures;
        public boolean waiting() { return waiting; }
    }

    /** The last thing seen in each slot next door. A slot that still holds the same stack needs no new key. */
    public static final class Mirror {
        private Object[] stacks = {};
        private CompoundTag[] tags = {};
        private AEKey[] keys = {};
        private int looks;

        private View view(Object neighbor, boolean room) {
            // Something may rewrite what an item carries without replacing it. Tags are compared, the rest is read afresh now and then.
            if ((++looks & 63) == 0) stacks = new Object[0];
            boolean plain = neighbor != null && Compat.plain(neighbor);
            if (neighbor instanceof IItemHandler items) {
                int size = items.getSlots();
                resize(size);
                var counts = room ? new int[size] : null;
                var limits = room ? new int[size] : null;
                for (int slot = 0; slot < size; slot++) {
                    var stack = items.getStackInSlot(slot);
                    if (stack != stacks[slot] || stack.getTag() != tags[slot] || stack.isEmpty() != (keys[slot] == null)
                            || keys[slot] != null && tags[slot] != null && !tags[slot].equals(((AEItemKey) keys[slot]).getTag())) {
                        stacks[slot] = stack;
                        tags[slot] = stack.getTag();
                        keys[slot] = AEItemKey.of(stack);
                    }
                    if (!room) continue;
                    counts[slot] = stack.getCount();
                    int limit = items.getSlotLimit(slot);
                    limits[slot] = !plain ? Integer.MAX_VALUE : limit <= 64 && !stack.isEmpty() ? Math.min(limit, stack.getMaxStackSize()) : limit;
                }
                return new View(keys.clone(), counts, limits);
            }
            if (!(neighbor instanceof IFluidHandler tanks)) return null;
            int size = tanks.getTanks();
            resize(size);
            var counts = new int[size];
            var limits = new int[size];
            for (int slot = 0; slot < size; slot++) {
                var stack = tanks.getFluidInTank(slot);
                Fluid fluid = stack.getFluid();
                if (fluid != stacks[slot] || stack.getTag() != tags[slot] || stack.isEmpty() != (keys[slot] == null)
                        || keys[slot] != null && tags[slot] != null && !((AEFluidKey) keys[slot]).matches(stack)) {
                    stacks[slot] = fluid;
                    tags[slot] = stack.getTag();
                    keys[slot] = AEFluidKey.of(stack);
                }
                counts[slot] = stack.getAmount();
                limits[slot] = plain ? tanks.getTankCapacity(slot) : Integer.MAX_VALUE;
            }
            return new View(keys.clone(), counts, limits);
        }

        private void resize(int size) {
            if (stacks.length == size) return;
            stacks = new Object[size];
            tags = new CompoundTag[size];
            keys = new AEKey[size];
        }
    }

    private record View(AEKey[] keys, int[] counts, int[] limits) {}
    private record Side(Object reach, AEKeyType kind, View view) {}
    private record Question(List<Side> sides, IPartitionList filter, boolean inverted, AEKey[] wanted, FuzzyMode fuzzy, long revision) {}
    private record Pull(AEKey key, int[] slots) {}
    /** For an import, what to take from where. For an export, which configured slots nothing can accept and where the rest fit. */
    private record Plan(IPartitionList filter, long revision, Map<Object, List<Pull>> pulls, Set<AEKeyType> types, long blocked, long open, Map<AEKey, int[]> targets, boolean idle) {}

    private static Plan choose(Question question) {
        var pulls = new java.util.IdentityHashMap<Object, List<Pull>>();
        if (question.wanted == null) {
            for (var side : question.sides) pulls.put(side.reach, side.view == null ? List.of() : pulls(question, side));
            var types = new HashSet<AEKeyType>();
            for (var key : question.filter.getItems()) types.add(key.getType());
            return new Plan(question.filter, question.revision, pulls, types, 0, 0, Map.of(), pulls.values().stream().allMatch(List::isEmpty));
        }
        long blocked = 0;
        var targets = new HashMap<AEKey, int[]>();
        for (int index = 0; index < question.wanted.length; index++) {
            var wanted = question.wanted[index];
            if (wanted == null || targets.containsKey(wanted)) continue;
            boolean known = false, open = false;
            for (var side : question.sides) {
                if (side.kind != wanted.getType()) continue;
                known = true;
                if (side.view == null) continue;
                var slots = accepting(side.view, wanted);
                if (slots.length > 0) targets.put(wanted, slots);
                open |= slots.length > 0 || question.fuzzy != null && similar(side.view, wanted, question.fuzzy);
            }
            if (known && !open) blocked |= 1L << index;
        }
        // The same thing may be configured twice. Every copy of it is blocked or open alike.
        for (int index = 0; index < question.wanted.length; index++) for (int other = 0; other < index; other++)
            if (question.wanted[index] != null && question.wanted[index].equals(question.wanted[other]) && (blocked >> other & 1) != 0) blocked |= 1L << index;
        long open = 0;
        for (int index = 0; index < question.wanted.length; index++) if (question.wanted[index] != null && (blocked >> index & 1) == 0) open |= 1L << index;
        return new Plan(null, question.revision, Map.of(), Set.of(), blocked, open, targets, open == 0);
    }

    // AE2 takes each kind of thing where it first appears, then from every later slot that holds the same.
    private static List<Pull> pulls(Question question, Side side) {
        var filter = question.filter;
        boolean invert = !filter.isEmpty() && question.inverted;
        var found = new LinkedHashMap<AEKey, int[]>();
        var sizes = new HashMap<AEKey, Integer>();
        for (int slot = 0; slot < side.view.keys.length; slot++) {
            var key = side.view.keys[slot];
            if (key == null) continue;
            var slots = found.get(key);
            if (slots == null) {
                if ((filter.isEmpty() || filter.isListed(key)) == invert) continue;
                slots = new int[2];
            }
            int size = sizes.merge(key, 1, Integer::sum);
            if (size > slots.length) slots = Arrays.copyOf(slots, slots.length * 2);
            slots[size - 1] = slot;
            found.put(key, slots);
        }
        var result = new ArrayList<Pull>(found.size());
        found.forEach((key, slots) -> result.add(new Pull(key, Arrays.copyOf(slots, sizes.get(key)))));
        return result;
    }

    private static int[] accepting(View view, AEKey wanted) {
        var slots = new int[view.keys.length];
        int size = 0;
        for (int slot = 0; slot < slots.length; slot++)
            if (view.keys[slot] == null || view.counts[slot] < view.limits[slot] && view.keys[slot].equals(wanted)) slots[size++] = slot;
        return Arrays.copyOf(slots, size);
    }

    private static boolean similar(View view, AEKey wanted, FuzzyMode mode) {
        for (var key : view.keys) if (key != null && key.fuzzyEquals(wanted, mode)) return true;
        return false;
    }

    static void register(Machines machines) {
        machines.register(SCHEMA, TRANSFER, Machines.Source.ADAPTED, FAMILY, new Machines.Fields<Bus, Question, Plan>() {
            public Class<Bus> type() { return Bus.class; }
            public Traits hooks() { return HOOKS; }
            public Question read(Bus bus) { return Buses.read(bus); }
            public art.arcane.auramchronos.api.Interval commit(Bus bus, Plan plan) { throw new UnsupportedOperationException("AE2 owns the clock"); }
        });
    }

    private static Question read(Bus bus) {
        var config = (BusPlans.Config) ((IOBusPart) bus).getConfig();
        var sides = new ArrayList<Side>();
        for (var strategy : ((Strategies) bus.auramchronos$strategy()).auramchronos$strategies())
            if (strategy instanceof Reach reach) sides.add(new Side(strategy, reach.auramchronos$handling().getKeyType(), reach.auramchronos$mirror().view(reach.auramchronos$neighbor(), !bus.auramchronos$imports())));
        if (bus.auramchronos$imports()) return new Question(sides, bus.auramchronos$filter(), bus.auramchronos$inverted(), null, null, config.auramchronos$revision());
        var errand = bus.auramchronos$errand();
        int slots = Math.min(Long.SIZE, bus.auramchronos$slots());
        if (errand.wanted == null || errand.wanted.length != slots || errand.revision != config.auramchronos$revision()) {
            var wanted = new AEKey[slots];
            for (int slot = 0; slot < slots; slot++) wanted[slot] = ((IOBusPart) bus).getConfig().getKey(slot);
            errand.wanted = wanted;
            errand.revision = config.auramchronos$revision();
        }
        return new Question(sides, null, false, errand.wanted, bus.auramchronos$fuzzy(), config.auramchronos$revision());
    }

    private final Chronos runtime;
    private final TreeMap<Integer, List<IOBusPart>> agenda = new TreeMap<>();
    private static Errand current;

    Buses(Chronos runtime) { this.runtime = runtime; }

    private static Buses of(IOBusPart part) {
        if (!(part.getLevel() instanceof ServerLevel world) || !world.getServer().isSameThread() || MachineEngine.network(world, TRANSFER) == null) return null;
        var runtime = Chronos.owner(world.getServer());
        return runtime == null || runtime.workers() == 0 || ((Bus) part).auramchronos$errand().failures >= FAILURE_LIMIT ? null : runtime.buses();
    }

    /** Runs one visit from AE2. Without an answer the bus does nothing and is visited again the moment it has one. */
    public static boolean work(IOBusPart part, BooleanSupplier original) {
        var errand = ((Bus) part).auramchronos$errand();
        errand.waiting = false;
        var buses = of(part);
        if (buses == null) {
            errand.plan = null;
            return original.getAsBoolean();
        }
        var plan = errand.plan;
        errand.plan = null;
        if (plan == null || plan.revision != ((BusPlans.Config) part.getConfig()).auramchronos$revision()
                || ((Bus) part).auramchronos$imports() && plan.filter != ((Bus) part).auramchronos$filter()) {
            errand.waiting = true;
            buses.ask(part, errand);
            return false;
        }
        // AE2 would look at everything next door and leave it there.
        if (plan.idle) return false;
        var outer = current;
        current = errand;
        errand.using = plan;
        errand.missed = errand.moved = false;
        long start = System.nanoTime();
        try {
            boolean worked = original.getAsBoolean();
            // Something the plan named was gone. That only matters when there was nothing else to move.
            boolean stale = errand.missed && !errand.moved;
            if (worked && !stale && part.getLevel().getServer().getTickCount() - errand.planned < LASTS) errand.plan = plan;
            // The neighbor changed under the plan. One fresh look, then AE2's usual back-off applies.
            errand.waiting = !worked && stale && !errand.retried;
            errand.retried = errand.waiting;
            if (errand.waiting) buses.ask(part, errand);
            return worked;
        } finally {
            errand.using = null;
            current = outer;
            buses.runtime.lane().applied(SOURCE, System.nanoTime() - start);
        }
    }

    /** Buses that ask in the same turn share one question. Asking costs more than what most of them want to know. */
    private static final int SHARED = 16;
    private record Rider(IOBusPart part, Errand errand) {}
    private record Round(Question[] questions) {}
    private record Plans(Plan[] plans) {}
    private List<Rider> gathering;

    private static Plans choose(Round round) {
        var plans = new Plan[round.questions.length];
        for (int index = 0; index < plans.length; index++) if (round.questions[index] != null) plans[index] = choose(round.questions[index]);
        return new Plans(plans);
    }

    private void ask(IOBusPart part, Errand errand) {
        if (errand.pending) return;
        errand.pending = true;
        if (gathering != null) {
            gathering.add(new Rider(part, errand));
            if (gathering.size() == SHARED) gathering = null;
            return;
        }
        var stops = gathering = new ArrayList<>(SHARED);
        stops.add(new Rider(part, errand));
        var world = (ServerLevel) part.getLevel();
        var pos = part.getHost().getBlockEntity().getBlockPos();
        int now = world.getServer().getTickCount();
        runtime.lane().request(new PredictionLane.Priority(Chronos.area(world, pos), now, 0, Chronos.distance(world, pos), SOURCE), now, Buses::choose, () -> {
            if (gathering == stops) gathering = null;
            var questions = new Question[stops.size()];
            for (int index = 0; index < questions.length; index++) questions[index] = look(stops.get(index));
            return new Round(questions);
        }, answer -> {
            for (int index = 0; index < stops.size(); index++) finish(stops.get(index), answer.value() == null ? null : answer.value().plans[index], answer.failure());
        });
    }

    // One bus that cannot be read must not cost the others their answer.
    private static Question look(Rider stop) {
        try {
            return read((Bus) stop.part);
        } catch (RuntimeException problem) {
            com.mojang.logging.LogUtils.getLogger().warn("Chronos could not read an AE2 bus", problem);
            return null;
        }
    }

    private void finish(Rider stop, Plan plan, String failure) {
        var errand = stop.errand;
        var part = stop.part;
        errand.pending = false;
        if (plan != null) {
            errand.failures = 0;
            errand.plan = plan;
            errand.planned = part.getLevel() == null ? 0 : part.getLevel().getServer().getTickCount();
        } else if (!"closed".equals(failure) && ++errand.failures == FAILURE_LIMIT)
            com.mojang.logging.LogUtils.getLogger().error("Chronos returned an AE2 bus at {} to its own search: {}", part.getHost().getBlockEntity().getBlockPos(), failure);
        if (!errand.waiting) return;
        var node = part.getMainNode().getNode();
        if (node == null) return;
        var schedule = (Schedule) node.getGrid().getTickManager();
        if (plan == null || !plan.idle) {
            schedule.auramchronos$again(node);
            return;
        }
        // Nothing to come back early for. By AE2's next visit there may be, so that one gets a fresh look.
        errand.waiting = errand.retried = false;
        errand.plan = null;
        plan(part, schedule.auramchronos$turns(node));
    }

    private void plan(IOBusPart part, int turns) {
        agenda.computeIfAbsent(part.getLevel().getServer().getTickCount() + Math.max(1, turns - 1), ignored -> new ArrayList<>()).add(part);
    }

    /** AE2 will visit this bus after the given number of turns. Ask one turn ahead, so the answer is there on time. */
    public static void expect(IOBusPart part, int turns) {
        var errand = ((Bus) part).auramchronos$errand();
        if (errand.waiting || errand.pending || errand.plan != null && part.getLevel().getServer().getTickCount() + turns - errand.planned < LASTS) return;
        var buses = of(part);
        if (buses != null) buses.plan(part, turns);
    }

    void turn(int now) {
        while (!agenda.isEmpty() && agenda.firstKey() <= now) for (var part : agenda.pollFirstEntry().getValue()) {
            var errand = ((Bus) part).auramchronos$errand();
            if (errand.plan == null && !errand.pending && part.getLevel() != null && part.getMainNode().isActive() && ((Bus) part).auramchronos$strategy() != null)
                ask(part, errand);
        }
    }

    void close() {
        agenda.clear();
        gathering = null;
    }

    /** Whether the plan rules out this configured slot. */
    public static boolean blocked(int slot) { return current != null && slot < Long.SIZE && (current.using.blocked >> slot & 1) != 0; }

    /** The next configured slot that has somewhere to go, or the limit when none is left. Negative means no plan is in use. */
    public static int next(int slot, int limit) {
        if (current == null) return -1;
        long left = slot < Long.SIZE ? current.using.open >>> slot : 0;
        return left == 0 ? limit : Math.min(limit, slot + Long.numberOfTrailingZeros(left));
    }

    /** The kinds of thing an import's filter names, or null when no plan is in use for it. */
    public static Set<AEKeyType> types(IPartitionList filter) { return current != null && current.using.filter == filter ? current.using.types : null; }

    /** Follows AE2's own import rule over the chosen slots. Null means no plan is in use. */
    public static Boolean pull(Reach reach, StackTransferContext context) {
        if (current == null) return null;
        var pulls = current.using.pulls.get(reach);
        if (pulls == null) return null;
        var kind = reach.auramchronos$handling().getKeyType();
        var neighbor = context.isKeyTypeEnabled(kind) ? reach.auramchronos$neighbor() : null;
        if (neighbor == null) return false;
        long unit = kind.getAmountPerOperation(), remaining = context.getOperationsRemaining() * unit;
        var network = context.getInternalStorage().getInventory();
        var source = context.getActionSource();
        ExternalStorageFacade facade = null;
        for (var pull : pulls) {
            if (remaining <= 0) break;
            int first = neighbor instanceof IItemHandler items ? first(items, (AEItemKey) pull.key, pull.slots) : 0;
            if (first < 0) {
                current.missed = true;
                continue;
            }
            long room = network.insert(pull.key, remaining, Actionable.SIMULATE, source);
            if (room <= 0) continue;
            long taken;
            if (neighbor instanceof IItemHandler items) taken = take(items, (AEItemKey) pull.key, pull.slots, first, Ints.saturatedCast(room));
            else {
                if (facade == null) facade = facade(reach, neighbor);
                taken = facade.extract(pull.key, room, Actionable.MODULATE, source);
            }
            if (taken <= 0) {
                current.missed = true;
                continue;
            }
            current.moved = true;
            long inserted = network.insert(pull.key, taken, Actionable.MODULATE, source);
            if (inserted < taken) {
                if (facade == null) facade = facade(reach, neighbor);
                long leftover = taken - inserted;
                leftover -= facade.insert(pull.key, leftover, Actionable.MODULATE, source);
                if (leftover > 0) appeng.core.AELog.warn("Extracted %dx%s from adjacent storage and voided it because network refused insert", leftover, pull.key);
            }
            context.reduceOperationsRemaining(Math.max(1, inserted / unit));
            remaining -= inserted;
        }
        return false;
    }

    @SuppressWarnings("unchecked") private static ExternalStorageFacade facade(Reach reach, Object neighbor) {
        return ((HandlerStrategy<Object, ?>) reach.auramchronos$handling()).getFacade(neighbor);
    }

    private static int together(IItemHandler items, int slots, java.util.function.IntSupplier transfer) {
        return slots > 1 && items instanceof InvWrapper wrapper && wrapper.getInv() instanceof BlockEntity container ? Notices.together(container, transfer) : transfer.getAsInt();
    }

    // Comparing a stack with a key can mean writing out what other mods attached to it, so no slot is compared twice.
    private static int first(IItemHandler items, AEItemKey key, int[] slots) {
        for (int index = 0; index < slots.length; index++) if (slots[index] < items.getSlots() && key.matches(items.getStackInSlot(slots[index]))) return index;
        return -1;
    }

    private static int take(IItemHandler items, AEItemKey key, int[] slots, int first, int wanted) {
        return together(items, slots.length - first, () -> empty(items, key, slots, first, wanted));
    }

    private static int empty(IItemHandler items, AEItemKey key, int[] slots, int first, int wanted) {
        int total = 0;
        for (int index = first; index < slots.length && total < wanted; index++) {
            int slot = slots[index];
            if (index > first && (slot >= items.getSlots() || !key.matches(items.getStackInSlot(slot)))) continue;
            while (total < wanted) {
                int taken = items.extractItem(slot, wanted - total, false).getCount();
                if (taken <= 0) break;
                total += taken;
            }
        }
        return total;
    }

    /** Offers an export to the slots that can hold it. Returns -1 when no plan covers this kind of thing. */
    public static long push(Object neighbor, AEKey what, long amount, Actionable mode) {
        if (current == null || !(neighbor instanceof IItemHandler items) || !(what instanceof AEItemKey key)) return -1;
        var slots = current.using.targets.get(what);
        if (slots == null) return -1;
        if (amount <= 0) return 0;
        if (mode.isSimulate() && items.getClass() == InvWrapper.class) {
            int room = room((InvWrapper) items, key, slots, Ints.saturatedCast(amount));
            if (room == 0) current.missed = true;
            return room;
        }
        int offered = Ints.saturatedCast(amount), accepted = together(items, slots.length, () -> fill(items, key, slots, offered, mode.isSimulate()));
        if (accepted > 0) current.moved |= !mode.isSimulate();
        else if (offered > 0) current.missed = true;
        return accepted;
    }

    private static int fill(IItemHandler items, AEItemKey key, int[] slots, int offered, boolean simulate) {
        ItemStack stack = key.toStack(offered);
        for (int slot : slots) {
            if (stack.isEmpty()) break;
            if (slot < items.getSlots()) stack = items.insertItem(slot, stack, simulate);
        }
        return offered - stack.getCount();
    }

    // What an ordinary container would take, by its own rules, without making stacks to try it with.
    private static int room(InvWrapper items, AEItemKey key, int[] slots, int wanted) {
        var container = items.getInv();
        var stack = key.getReadOnlyStack();
        long room = 0;
        for (int slot : slots) {
            if (room >= wanted) break;
            if (slot >= items.getSlots()) continue;
            var held = container.getItem(slot);
            int free = Math.min(stack.getMaxStackSize(), items.getSlotLimit(slot)) - held.getCount();
            if (free > 0 && (held.isEmpty() || ItemHandlerHelper.canItemStacksStack(stack, held)) && container.canPlaceItem(slot, stack)) room += free;
        }
        return (int) Math.min(room, wanted);
    }
}
