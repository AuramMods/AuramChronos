package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;

import java.util.List;

final class EngineContainerReplay {
    private static final BlockPos LEFT = new BlockPos(335, 74, 12);
    private static final BlockPos RIGHT = LEFT.east();
    private static final BlockPos TRAP = LEFT.north(4);
    private static final BlockPos BARREL = LEFT.south(4);
    private static final BlockPos ENDER = LEFT.east(5);
    private static final List<BlockPos> ALL = List.of(LEFT, RIGHT, TRAP, BARREL, ENDER);
    private LazyOptional<IItemHandler> paired;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            for (var pos : ALL) {
                if (world.getBlockEntity(pos) instanceof BaseContainerBlockEntity live) live.clearContent();
                world.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 18);
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
            }
            var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
            world.setBlock(LEFT, chest.setValue(ChestBlock.TYPE, ChestType.LEFT), 18);
            world.setBlock(RIGHT, chest.setValue(ChestBlock.TYPE, ChestType.RIGHT), 18);
            world.setBlock(TRAP, Blocks.TRAPPED_CHEST.defaultBlockState(), 18);
            world.setBlock(BARREL, Blocks.BARREL.defaultBlockState(), 18);
            world.setBlock(ENDER, Blocks.ENDER_CHEST.defaultBlockState(), 18);
            for (var pos : ALL) {
                var live = world.getBlockEntity(pos);
                witness.storage(live, this, "no animation slot", "openers");
                witness.scheduled(live, "recheck", this, "open", "absent viewer", "normal close", "stop rechecking");
            }
            var visitor = EngineStorageReplay.visitor(world, LEFT);
            world.setBlock(RIGHT.above(), Blocks.STONE.defaultBlockState(), 18);
            if (world.getBlockState(LEFT).getMenuProvider(world, LEFT) != null) throw new AssertionError("blocked paired menu");
            paired = world.getBlockEntity(LEFT).getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP);
            var slots = paired.orElseThrow(AssertionError::new);
            if (slots.getSlots() != 54 || !slots.insertItem(33, new ItemStack(Items.BRICK), true).isEmpty()
                    || !slots.getStackInSlot(33).isEmpty() || !slots.insertItem(33, new ItemStack(Items.BRICK), false).isEmpty())
                throw new AssertionError("paired sided handler");
            world.setBlock(RIGHT.above(), Blocks.AIR.defaultBlockState(), 18);
            var menu = (ChestMenu) world.getBlockState(LEFT).getMenuProvider(world, LEFT).createMenu(31, visitor.getInventory(), visitor);
            if (menu.getRowCount() != 6 || !menu.getSlot(33).getItem().is(Items.BRICK)) throw new AssertionError("paired inventory");
            menu.removed(visitor);
        }
        if (turn == 24 || turn == 43) {
            var visitor = EngineStorageReplay.visitor(world, LEFT);
            for (var pos : ALL) {
                var live = world.getBlockEntity(pos);
                if (live instanceof EnderChestBlockEntity ender) {
                    var personal = visitor.getEnderChestInventory();
                    personal.setActiveChest(ender);
                    personal.startOpen(visitor);
                    if (!personal.isActiveChest(ender)) throw new AssertionError("personal storage");
                    if (turn == 43) personal.stopOpen(visitor);
                } else {
                    var container = (BaseContainerBlockEntity) live;
                    container.startOpen(visitor);
                    if (turn == 43) container.stopOpen(visitor);
                }
            }
            verify(world, turn == 24);
        }
        if (turn == 32 || turn == 51) {
            verify(world, false);
            for (var pos : ALL) {
                EngineWitness.verifyUnticked(world.getBlockEntity(pos));
                if (world.getBlockTicks().hasScheduledTick(pos, world.getBlockState(pos).getBlock()))
                    throw new AssertionError("closed container rescheduled at " + pos);
            }
        }
        if (turn == 58) {
            if (!paired.orElseThrow(AssertionError::new).extractItem(33, 1, false).is(Items.BRICK)) throw new AssertionError("lost paired item");
            world.setBlockAndUpdate(RIGHT, Blocks.AIR.defaultBlockState());
            var single = world.getBlockEntity(LEFT).getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP);
            if (paired.isPresent() || single.orElseThrow(AssertionError::new).getSlots() != 27) throw new AssertionError("stale double chest");
        }
    }

    private static void verify(ServerLevel world, boolean open) {
        int expected = open ? 1 : 0;
        if (ChestBlockEntity.getOpenCount(world, LEFT) != expected || ChestBlockEntity.getOpenCount(world, RIGHT) != expected
                || world.getBlockState(TRAP).getDirectSignal(world, TRAP, Direction.UP) != expected
                || world.getBlockState(BARREL).getValue(BarrelBlock.OPEN) != open) throw new AssertionError("viewer count " + expected);
    }
}
