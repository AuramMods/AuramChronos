package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.smoke.mixin.ChronosTickerAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

import java.util.List;

final class OrderReplay {
    private final ServerLevel world;
    private final BlockPos pos;
    private final List<String> events;
    private final CampfireBlockEntity fire;
    private ShulkerBoxBlockEntity box;
    private final TickingBlockEntity wrapper;
    private final CompoundTag empty;
    private int step;
    private boolean inside;

    OrderReplay(ServerLevel world, BlockPos pos, List<String> events) {
        this.world = world;
        this.pos = pos;
        this.events = events;
        world.addBlockEntityTicker(new Marker(true));
        world.setBlockAndUpdate(pos, Blocks.CAMPFIRE.defaultBlockState());
        fire = (CampfireBlockEntity) world.getBlockEntity(pos);
        wrapper = ((ChronosTickerAccess) world.getChunkAt(pos)).chronosSmoke$tickers().get(pos);
        empty = fire.saveWithoutMetadata().copy();
        if (ChronosWorkshop.RACK) {
            world.setBlockAndUpdate(pos.above(2), Blocks.SHULKER_BOX.defaultBlockState());
            box = (ShulkerBoxBlockEntity) world.getBlockEntity(pos.above(2));
        }
        world.addBlockEntityTicker(new Marker(false));
    }

    private final class Marker implements TickingBlockEntity {
        private final boolean first;
        Marker(boolean first) { this.first = first; }
        @Override public BlockPos getPos() { return pos; }
        @Override public String getType() { return "chronos:order"; }
        @Override public boolean isRemoved() { return step > 23; }

        @Override public void tick() {
            if (inside == first) throw new AssertionError("Marker order " + step);
            inside = first;
            if (first) before();
            else {
                after();
                step++;
            }
        }
    }

    private void before() {
        if (box != null) {
            switch (step) {
                case 4 -> box.triggerEvent(1, 1);
                case 17 -> checkLid(1);
                case 18 -> {
                    box.triggerEvent(1, 0);
                    box.triggerEvent(1, 1);
                }
                case 23 -> world.removeBlock(box.getBlockPos(), false);
            }
        }
        switch (step) {
            case 4 -> insert(fire);
            case 5, 11, 15 -> fire.load(empty.copy());
            case 10 -> check(fire, 0);
            case 12 -> {
                var data = empty.copy();
                data.putIntArray("CookingTimes", new int[]{8, 0, 0, 0});
                data.putIntArray("CookingTotalTimes", new int[]{200, 0, 0, 0});
                fire.load(data);
            }
            case 14 -> world.setBlockAndUpdate(pos, fire.getBlockState().setValue(CampfireBlock.LIT, false));
            case 16 -> world.setBlockAndUpdate(pos, Blocks.CAMPFIRE.defaultBlockState());
            case 20 -> {
                world.removeBlock(pos, false);
                world.setBlockAndUpdate(pos, Blocks.CAMPFIRE.defaultBlockState());
                var replacement = (CampfireBlockEntity) world.getBlockEntity(pos);
                if (replacement == fire || !wrapper.isRemoved()) throw new AssertionError("Stale wrapper");
                insert(replacement);
            }
            case 22 -> check((CampfireBlockEntity) world.getBlockEntity(pos), 1);
            case 23 -> world.removeBlock(pos, false);
        }
    }

    private void after() {
        if (box != null) {
            switch (step) {
                case 4 -> checkLid(.1F);
                case 16 -> {
                    box.triggerEvent(1, 0);
                    checkLid(1);
                }
                case 17 -> checkLid(.9F);
                case 18 -> checkLid(1);
            }
        }
        var tickers = ((MachineDispatch.Order) world).auramchronos$order();
        if (tickers.contains(wrapper) != (step < 20)) throw new AssertionError("Lost or stale list entry at " + step);
        switch (step) {
            case 4, 10 -> check(fire, 1);
            case 9 -> {
                insert(fire);
                check(fire, 0);
            }
            case 14 -> check(fire, 6);
            case 20 -> check((CampfireBlockEntity) world.getBlockEntity(pos), 0);
        }
    }

    private void checkLid(float expected) {
        float actual = box.getProgress(1);
        if (actual != expected) throw new AssertionError("Lid " + step + ": " + actual + " != " + expected);
        events.add("lid:" + step + ":" + inside + ":" + actual);
    }

    private void insert(CampfireBlockEntity machine) {
        if (!machine.placeFood(null, new ItemStack(Items.BEEF), 200)) throw new AssertionError("Missing food");
    }

    private void check(CampfireBlockEntity machine, int expected) {
        int actual = machine.saveWithoutMetadata().getIntArray("CookingTimes")[0];
        if (actual != expected) throw new AssertionError("Order " + step + ": " + actual + " != " + expected);
        events.add("order:" + step + ":" + inside + ":" + actual);
    }
}
