package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static art.arcane.auramchronos.api.Operations.*;
import static art.arcane.auramchronos.api.Machines.Source.ADAPTED;

public final class GameEvents {
    private GameEvents() {}
    public static final Key MERGE = new Key(Kind.ENTITY, "minecraft:item", "merge");
    public static final Key INVENTORY = new Key(Kind.ENTITY, "minecraft:player", "inventory");

    public static Key button(ButtonBlock block) {
        return new Key(Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(block).toString(), "button");
    }

    private static final Traits SWITCH = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("arrows", Direction.READ, Scope.NEIGHBOR), new Port("state", Direction.BOTH, Scope.LOCAL)),
            Set.of("neighbors", "sound", "game-event"), Set.of(Effect.SIGNAL, Effect.EVENT),
            Set.of(Wake.DEADLINE, Wake.INPUT), Set.of(Stop.CALLBACK));

    public static final class Button {
        public final Level world;
        public final BlockPos pos;
        public final BlockState state;
        public final boolean arrows;
        public final int duration;
        public AbstractArrow arrow;

        public Button(Level world, BlockPos pos, BlockState state, boolean arrows, int duration) {
            this.world = world;
            this.pos = pos;
            this.state = state;
            this.arrows = arrows;
            this.duration = duration;
        }
    }
    public interface ButtonEffects { void auramchronos$button(Button event, boolean pressed); }
    record Contact(boolean powered, boolean occupied) {}
    enum Pulse { REST, PRESS, RELEASE, HOLD }
    static Pulse pulse(Contact contact) {
        if (contact.occupied) return contact.powered ? Pulse.HOLD : Pulse.PRESS;
        return contact.powered ? Pulse.RELEASE : Pulse.REST;
    }

    private static final class Switch implements Machines.Event<Button, Contact, Pulse> {
        public Class<Button> type() { return Button.class; }
        public Traits hooks() { return SWITCH; }
        public Contact read(Button event) {
            if (event.arrows) {
                var bounds = event.state.getShape(event.world, event.pos).bounds().move(event.pos);
                var arrows = event.world.getEntitiesOfClass(AbstractArrow.class, bounds);
                if (!arrows.isEmpty()) event.arrow = arrows.get(0);
            }
            return new Contact(event.state.getValue(ButtonBlock.POWERED), event.arrow != null);
        }
        public void apply(Button event, Pulse pulse) {
            if (pulse == Pulse.PRESS || pulse == Pulse.RELEASE)
                ((ButtonEffects) event.state.getBlock()).auramchronos$button(event, pulse == Pulse.PRESS);
            if (pulse == Pulse.HOLD || pulse == Pulse.PRESS)
                event.world.scheduleTick(event.pos.immutable(), event.state.getBlock(), event.duration);
        }
    }

    private static final Traits DROPS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("pair", Direction.BOTH, Scope.NEIGHBOR)), Set.of("pickup", "tracking", "despawn"),
            Set.of(Effect.INVENTORY, Effect.WRITE_COUNTER, Effect.EVENT), Set.of(Wake.INPUT, Wake.REMOVE), Set.of(Stop.CALLBACK));
    public record Pair(ItemEntity receiver, ItemStack held, ItemEntity donor, ItemStack offered) {}
    public interface Drop {
        int auramchronos$delay();
        void auramchronos$mergeClocks(int age, int delay);
    }
    record Stacks(int held, int limit, int offered) {}
    record Merge(int held, int transferred) {}
    static Merge combine(Stacks stacks) {
        int moved = Math.min(stacks.offered, Math.min(64, stacks.limit) - stacks.held);
        return new Merge(stacks.held + moved, moved);
    }

    private static final class Drops implements Machines.Event<Pair, Stacks, Merge> {
        public Class<Pair> type() { return Pair.class; }
        public Traits hooks() { return DROPS; }
        public String reject(Pair pair) {
            return pair.receiver.getClass() == ItemEntity.class && pair.donor.getClass() == ItemEntity.class
                    && pair.held.getCount() <= 64 ? null : "custom-drop";
        }
        public Stacks read(Pair pair) { return new Stacks(pair.held.getCount(), pair.held.getMaxStackSize(), pair.offered.getCount()); }
        public void apply(Pair pair, Merge merge) {
            var result = pair.held.copyWithCount(merge.held);
            pair.offered.shrink(merge.transferred);
            pair.receiver.setItem(result);
            var receiver = (Drop) pair.receiver;
            receiver.auramchronos$mergeClocks(Math.min(pair.receiver.getAge(), pair.donor.getAge()),
                    Math.max(receiver.auramchronos$delay(), ((Drop) pair.donor).auramchronos$delay()));
            if (pair.offered.isEmpty()) pair.donor.discard();
        }
    }

    private static final Traits CARRIED = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("slots", Direction.BOTH, Scope.LOCAL)), Set.of("selection", "equipment", "menu"),
            Set.of(Effect.INVENTORY, Effect.EVENT), Set.of(Wake.INPUT), Set.of(Stop.CALLBACK));
    public record Carried(Inventory owner, List<NonNullList<ItemStack>> compartments) {}

    public static final class Slots extends NonNullList<ItemStack> {
        private final TreeSet<Integer> present = new TreeSet<>();
        public Slots(NonNullList<ItemStack> initial) {
            super(initial, ItemStack.EMPTY);
            for (int index = 0; index < initial.size(); index++) if (initial.get(index) != ItemStack.EMPTY) present.add(index);
        }
        @Override public ItemStack set(int index, ItemStack stack) {
            var old = super.set(index, stack);
            if (stack == ItemStack.EMPTY) present.remove(index);
            else present.add(index);
            return old;
        }
        void deliver(Inventory owner, int offset) {
            for (Integer index = present.ceiling(0); index != null; index = present.higher(index)) {
                var stack = get(index);
                if (!stack.isEmpty()) stack.onInventoryTick(owner.player.level(), owner.player, offset + index, owner.selected);
            }
        }
    }

    private static final class Equipment implements Machines.Event<Carried, Sizes, Layout> {
        public Class<Carried> type() { return Carried.class; }
        public Traits hooks() { return CARRIED; }
        public String reject(Carried live) {
            if (live.compartments.size() < 3) return "missing-compartments";
            for (int index = 0; index < 3; index++)
                if (!(live.compartments.get(index) instanceof Slots)) return "unindexed-compartment";
            return null;
        }
        public Sizes read(Carried live) { return new Sizes(live.compartments.get(0).size(), live.compartments.get(1).size()); }
        public void apply(Carried live, Layout offsets) {
            ((Slots) live.compartments.get(0)).deliver(live.owner, 0);
            ((Slots) live.compartments.get(1)).deliver(live.owner, offsets.armor);
            ((Slots) live.compartments.get(2)).deliver(live.owner, offsets.hand);
            int offset = offsets.hand + live.compartments.get(2).size();
            for (int extra = 3; extra < live.compartments.size(); extra++) {
                var group = live.compartments.get(extra);
                for (int index = 0; index < group.size(); index++, offset++) {
                    var stack = group.get(index);
                    if (!stack.isEmpty()) stack.onInventoryTick(live.owner.player.level(), live.owner.player,
                            offset, live.owner.selected);
                }
            }
        }
    }
    record Sizes(int main, int armor) {}
    record Layout(int armor, int hand) {}

    static void register(Machines machines) {
        var buttons = new Family<>("button", Contact.class, Pulse.class, SWITCH, GameEvents::pulse);
        var binding = new Switch();
        for (var block : BuiltInRegistries.BLOCK) {
            if (block.getClass() == ButtonBlock.class)
                machines.register(SCHEMA, button((ButtonBlock) block), ADAPTED, buttons, binding);
        }
        machines.register(SCHEMA, MERGE, ADAPTED, new Family<>("drops", Stacks.class, Merge.class, DROPS,
                GameEvents::combine), new Drops());
        machines.register(SCHEMA, INVENTORY, ADAPTED, new Family<>("carried", Sizes.class, Layout.class, CARRIED,
                sizes -> new Layout(sizes.main, sizes.main + sizes.armor)), new Equipment());
    }
}
