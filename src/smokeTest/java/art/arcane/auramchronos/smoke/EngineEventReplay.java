package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.List;

final class EngineEventReplay {
    private static final BlockPos SWITCH = new BlockPos(329, 225, 13);
    private final List<String> reference = new ArrayList<>();
    private Inventory carried;
    private ItemStack overflow;
    private ItemEntity first, second, expiring;

    private ItemEntity drop(ServerLevel world, double position, int amount) {
        var entity = new ItemEntity(world, position, 228, 12.5, new ItemStack(Items.CARROT, amount), 0, 0, 0);
        entity.setNoGravity(true);
        entity.setNoPickUpDelay();
        entity.canUpdate(false);
        if (!world.addFreshEntity(entity)) throw new AssertionError("Missing item");
        return entity;
    }

    private void step(ServerLevel world, ItemEntity entity, int turn) {
        if (entity.isRemoved()) return;
        entity.tickCount = 36 + turn;
        entity.canUpdate(true);
        try {
            world.tickNonPassenger(entity);
        } finally {
            entity.canUpdate(false);
        }
    }

    private void press(ServerLevel world, BlockPos pos, ButtonBlock block) {
        world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var state = block.defaultBlockState().setValue(ButtonBlock.FACE, AttachFace.FLOOR);
        world.setBlockAndUpdate(pos, state);
        block.press(state, world, pos);
    }

    void before(ServerLevel world, int turn, boolean enabled) {
        if (turn == 1) {
            press(world, SWITCH, (ButtonBlock) Blocks.STONE_BUTTON);
            press(world, SWITCH.east(2), (ButtonBlock) Blocks.OAK_BUTTON);
            carried = FakePlayerFactory.getMinecraft(world).getInventory();
            carried.clearContent();
            carried.selected = 2;
            for (int slot : new int[] {2, 35, 36, 40}) {
                var stack = new ItemStack(Items.STICK);
                stack.setPopTime(7);
                carried.setItem(slot, stack);
            }
            if (ModList.get().isLoaded("biginventory")) {
                overflow = new ItemStack(Items.STICK);
                overflow.setPopTime(7);
                try {
                    var type = Class.forName("dev.auram.biginventory.Backpack");
                    var backpack = type.getMethod("of", Inventory.class).invoke(null, carried);
                    type.getMethod("prepareSlot", int.class, ItemStack.class).invoke(backpack, 41, overflow);
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError(failure);
                }
                carried.setItem(41, overflow);
            }
            first = drop(world, 332.4, 4);
            second = drop(world, 332.5, 3);
            expiring = drop(world, 340, 1);
            expiring.lifespan = 11;
        }
        if (turn == 3) carried.removeItemNoUpdate(35);
        if (turn == 4) {
            var stack = new ItemStack(Items.STICK);
            stack.setPopTime(6);
            carried.items.set(30, stack);
        }
        if (turn == 6) carried.getItem(30).setCount(0);
        if (turn == 7) carried.items.get(30).setCount(1);
        if (turn <= 32) {
            if (turn == 3) second.setPickUpDelay(12);
            if (turn == 4) first.setNoPickUpDelay();
            boolean pairing = enabled && !second.isRemoved();
            long merges = pairing ? MachineEngine.status(world).getOrDefault("event.merge", 0L) : 0;
            step(world, first, turn);
            step(world, second, turn);
            step(world, expiring, turn);
            if (pairing && second.isRemoved() && MachineEngine.status(world).getOrDefault("event.merge", 0L) != merges + 1)
                throw new AssertionError("Expected one owned drop merge");
            if (turn == 16) first.playerTouch(carried.player);
            carried.tick();
        }
    }

    private String describe(ItemEntity entity) {
        if (entity.isRemoved()) return "removed";
        var tag = new CompoundTag();
        entity.addAdditionalSaveData(tag);
        return entity.getItem().getCount() + ":" + tag.getInt("Age") + ":" + tag.getInt("PickupDelay");
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        if (turn > 45) return;
        var stone = world.getBlockState(SWITCH).getValue(ButtonBlock.POWERED);
        var wood = world.getBlockState(SWITCH.east(2)).getValue(ButtonBlock.POWERED);
        String row = stone + ":" + wood + ":" + describe(first) + ":" + describe(second) + ":" + describe(expiring)
                + ":" + carried.countItem(Items.CARROT);
        for (int slot : new int[] {2, 30, 35, 36, 40}) row += ":" + carried.getItem(slot).getPopTime();
        if (overflow != null && overflow.getPopTime() != Math.max(0, 7 - turn))
            throw new AssertionError("overflow slot at " + turn + ": " + overflow.getPopTime());
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 1).equals(row)) throw new AssertionError("Game events at " + turn + ": "
                + reference.get(turn - 1) + " vs " + row);
        if (turn == 5 && (!second.isRemoved() || first.getItem().getCount() != 7)) throw new AssertionError("merge " + row);
        if (turn == 3 && !describe(first).equals("7:3:12")) throw new AssertionError("merge clocks " + row);
        if (turn != 45) return;
        if (stone || wood || !expiring.isRemoved() || !first.isRemoved() || carried.countItem(Items.CARROT) != 7)
            throw new AssertionError("final game events " + row);
        var counters = MachineEngine.status(world);
        if (enabled && (counters.getOrDefault("event.merge", 0L) < 1 || counters.getOrDefault("event.inventory", 0L) < 32
                || counters.getOrDefault("event.button", 0L) < 2)) throw new AssertionError("Unowned game events " + counters);
    }
}
