package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

public final class CampfireWindow {
    public static final boolean ENABLED = ChronosWorkshop.IDLE && Boolean.getBoolean("lab.sleepReplay");
    private static final int INTERVAL = 100;
    private static final ThreadLocal<BlockPos> installing = new ThreadLocal<>();

    private static final class Slots extends NonNullList<ItemStack> {
        private Object revision = new Object();

        Slots() {
            super(Arrays.asList(ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY), ItemStack.EMPTY);
        }

        @Override public ItemStack set(int slot, ItemStack stack) {
            var previous = super.set(slot, stack);
            revision = new Object();
            return previous;
        }
    }

    public static boolean observing() {
        return ENABLED && ChronosLab.sleepWindow();
    }

    static void place(ServerLevel world, BlockPos pos, BlockState state) {
        if (!observing() || !state.is(Blocks.CAMPFIRE)) {
            world.setBlockAndUpdate(pos, state);
            return;
        }
        installing.set(pos);
        try {
            world.setBlockAndUpdate(pos, state);
        } finally {
            installing.remove();
        }
    }

    public static NonNullList<ItemStack> watch(NonNullList<ItemStack> initial, BlockPos pos) {
        if (!ENABLED || !pos.equals(installing.get()) || initial.getClass() != NonNullList.class || !empty(initial)) return initial;
        return new Slots();
    }

    private static boolean empty(NonNullList<ItemStack> items) {
        if (items.size() != 4) return false;
        for (int slot = 0; slot < 4; slot++) if (items.get(slot) != ItemStack.EMPTY) return false;
        return true;
    }

    private Object armed;
    private int remaining;
    private Decision pending;

    enum Decision { CHECK, SLEEP, WRITE, DUE }

    public void predict(CampfireBlockEntity fire) {
        if (pending != null) throw new AssertionError("Unmatched campfire dispatch");
        if (!(fire.getItems() instanceof Slots slots)) throw new AssertionError("Missing slot observer");
        if (armed == null) pending = Decision.CHECK;
        else if (armed != slots.revision) pending = Decision.WRITE;
        else pending = remaining == 0 ? Decision.DUE : Decision.SLEEP;
    }

    public void finishVisit() {
        if (pending == null) return;
        pending = null;
        armed = null;
    }

    public Decision verify(CampfireBlockEntity fire, BlockState state) {
        var decision = pending;
        if (decision == null) throw new AssertionError("Missing pre-dispatch prediction");
        pending = null;
        var slots = (Slots) fire.getItems();
        boolean quiet = fire.getClass() == CampfireBlockEntity.class && fire.getType() == BlockEntityType.CAMPFIRE
                && !fire.isRemoved() && state == fire.getBlockState() && state.is(Blocks.CAMPFIRE)
                && state.getValue(CampfireBlock.LIT) && empty(slots);
        if (decision == Decision.SLEEP) {
            if (!quiet || armed != slots.revision) throw new AssertionError("False sleep at " + fire.getBlockPos());
            remaining--;
        } else {
            armed = quiet ? slots.revision : null;
            remaining = INTERVAL - 1;
        }
        return decision;
    }

    static void exercise(CampfireBlockEntity fire) {
        var window = new CampfireWindow();
        var items = fire.getItems();
        var saved = fire.saveWithoutMetadata();
        window.expect(fire, Decision.CHECK);
        window.expect(fire, Decision.SLEEP);
        window.predict(fire);
        window.finishVisit();
        window.expect(fire, Decision.CHECK);
        var food = new ItemStack(Items.BEEF);
        items.set(0, food);
        items.set(0, ItemStack.EMPTY);
        window.expect(fire, Decision.WRITE);
        var view = items.subList(1, 3).listIterator();
        view.next();
        view.set(food);
        window.expect(fire, Decision.WRITE);
        food.shrink(1);
        window.expect(fire, Decision.CHECK);
        food.grow(1);
        window.expect(fire, Decision.CHECK);
        items.clear();
        window.expect(fire, Decision.CHECK);
        items.replaceAll(stack -> stack);
        window.expect(fire, Decision.WRITE);
        fire.load(saved);
        window.expect(fire, Decision.WRITE);
        for (int slot = 1; slot < INTERVAL; slot++) window.expect(fire, Decision.SLEEP);
        window.expect(fire, Decision.DUE);
        new CampfireWindow().expect(fire, Decision.CHECK);
    }

    private void expect(CampfireBlockEntity fire, Decision expected) {
        predict(fire);
        var actual = verify(fire, fire.getBlockState());
        if (actual != expected) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
