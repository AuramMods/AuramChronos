package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class EngineTransferReplay {
    static final BlockPos EDGE = new BlockPos(335, 225, 12);
    private static final BlockPos OPEN = EDGE.above(12);
    private final List<List<CompoundTag>> reference = new ArrayList<>();
    private final int[] visits = new int[5];
    private final List<HopperBlockEntity> hoppers = new ArrayList<>();
    private int bodies;
    private BarrelBlockEntity supply, sink;
    private IItemHandler insert, extract;
    private FurnaceBlockEntity furnace;
    private BarrelBlockEntity collected;
    private ItemEntity crossing;
    private MinecartChest cart;
    private EngineWitness.Counts observed;
    private long startWakes;
    private String index;

    private BarrelBlockEntity barrel(ServerLevel world, BlockPos pos) {
        if (world.getBlockEntity(pos) instanceof BarrelBlockEntity previous) previous.clearContent();
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        return (BarrelBlockEntity) world.getBlockEntity(pos);
    }

    private HopperBlockEntity hopper(ServerLevel world, BlockPos pos) {
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
        var hopper = (HopperBlockEntity) world.getBlockEntity(pos);
        hoppers.add(hopper);
        return hopper;
    }

    private ItemEntity drop(ServerLevel world, int east, ItemStack stack) {
        var item = new ItemEntity(world, OPEN.getX() + east + .5, OPEN.getY() + 1.3, OPEN.getZ() + .5, stack);
        item.setDeltaMovement(0, 0, 0);
        item.setNoGravity(true);
        if (!world.addFreshEntity(item)) throw new AssertionError("Cannot place intake item");
        return item;
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            Arrays.fill(visits, 0);
            bodies = 0;
            hoppers.clear();
            supply = barrel(world, EDGE.above());
            insert = supply.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElseThrow(AssertionError::new);
            barrel(world, EDGE.east().above());
            sink = barrel(world, EDGE.east(2));
            extract = sink.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.WEST).orElseThrow(AssertionError::new);
            for (int slot = 0; slot < sink.getContainerSize(); slot++) sink.setItem(slot, new ItemStack(Items.STONE, 64));
            hopper(world, EDGE);
            hopper(world, EDGE.east());
            var other = EDGE.north(3);
            barrel(world, other.east(2));
            barrel(world, other.east().above());
            hopper(world, other.east());
            hopper(world, other);
            world.setBlockAndUpdate(other.above(), Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(other.above(), Blocks.FURNACE.defaultBlockState().setValue(AbstractFurnaceBlock.LIT, true));
            furnace = (FurnaceBlockEntity) world.getBlockEntity(other.above());
            furnace.setItem(0, new ItemStack(Items.IRON_ORE));
            var state = furnace.saveWithoutMetadata();
            state.putInt("BurnTime", 120);
            state.putInt("CookTime", 170);
            state.putInt("CookTimeTotal", 200);
            furnace.load(state);
            collected = barrel(world, OPEN.east());
            world.setBlockAndUpdate(OPEN.above(), Blocks.AIR.defaultBlockState());
            hopper(world, OPEN);
            startWakes = MachineEngine.status(world).get("area.wakes");
            for (var live : hoppers) observed = witness.mixed(live, this, "moved", "opposite slot orders", "sided and cached",
                    "locked and jammed", "extra step", "empty intake", "item crossing", "chest cart", "source replacement");
        }
        if (turn == 60) crossing = drop(world, 2, new ItemStack(Items.GOLD_INGOT, 2));
        if (turn == 90) crossing.setPos(OPEN.getX() + .5, OPEN.getY() + 1.3, OPEN.getZ() + .5);
        if (turn == 149) {
            drop(world, 0, new ItemStack(Items.IRON_INGOT, 3));
            drop(world, 0, new ItemStack(Items.DIAMOND));
        }
        if (turn == 229) {
            cart = new MinecartChest(world, OPEN.getX() + .5, OPEN.getY() + 1.3, OPEN.getZ() + .5);
            cart.setNoGravity(true);
            cart.setItem(0, new ItemStack(Items.EMERALD));
            if (!world.addFreshEntity(cart)) throw new AssertionError("Cannot place intake cart");
        }
        if (turn == 230) {
            if (!cart.isEmpty()) throw new AssertionError("missed chest cart");
            cart.discard();
        }
        if (turn == 277) barrel(world, OPEN.above()).setItem(0, new ItemStack(Items.REDSTONE));
        if (turn == 320) world.setBlockAndUpdate(OPEN.above(), Blocks.AIR.defaultBlockState());
        if (turn == 10 || turn == 15) {
            var stack = new ItemStack(Items.STONE, 6);
            if (!insert.insertItem(0, stack, turn == 10).isEmpty()) throw new AssertionError("insert");
        }
        if (turn == 18) hoppers.get(0).setCooldown(13);
        if (turn == 54 || turn == 118) world.setBlockAndUpdate(EDGE.west(),
                (turn == 54 ? Blocks.REDSTONE_BLOCK : Blocks.AIR).defaultBlockState());
        if (turn == 79) sink.getItem(0).shrink(1);
        if (turn == 140 || turn == 160) {
            if (extract.extractItem(1, 6, turn == 140).getCount() != 6) throw new AssertionError("extract");
        }
        if (turn == 220) {
            supply = barrel(world, EDGE.above());
            supply.setItem(0, new ItemStack(Items.STONE));
        }
        if (turn == 232) hoppers.get(1).setCooldown(4);
        if (turn == 234) {
            var target = hoppers.get(1);
            HopperBlockEntity.pushItemsTick(world, target.getBlockPos(), target.getBlockState(), target);
        }
    }

    void visit(BlockEntity target, boolean body) {
        int index = hoppers.indexOf(target);
        if (index < 0) return;
        if (body) bodies++;
        else visits[index]++;
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        var row = new ArrayList<CompoundTag>();
        for (var hopper : hoppers) {
            var snapshot = hopper.saveWithoutMetadata().copy();
            snapshot.putLong("stamp", hopper.getLastUpdateTime() - world.getGameTime());
            row.add(snapshot);
        }
        row.add(supply.saveWithoutMetadata().copy());
        row.add(sink.saveWithoutMetadata().copy());
        row.add(furnace.saveWithoutMetadata().copy());
        var output = (BarrelBlockEntity) world.getBlockEntity(EDGE.north(3).east(2));
        row.add(output.saveWithoutMetadata().copy());
        row.add(collected.saveWithoutMetadata().copy());
        if (turn == 89 && enabled && (visits[4] != 1 || observed.count("source") != 1))
            throw new AssertionError("empty intake was polled " + counts());
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 1).equals(row)) throw new AssertionError("Transfer turn " + turn + ": "
                + reference.get(turn - 1) + " vs " + row);
        if (turn != 404) return;
        var stats = MachineEngine.status(world);
        index = " areaWakes=" + (stats.get("area.wakes") - startWakes) + " areaTests=" + stats.get("area.tests")
                + " areaLookups=" + stats.get("area.lookups") + " areaIndexed=" + stats.get("area.indexed");
        if (collected.countItem(Items.GOLD_INGOT) != 2 || collected.countItem(Items.IRON_INGOT) != 3
                || collected.countItem(Items.DIAMOND) != 1 || collected.countItem(Items.EMERALD) != 1
                || collected.countItem(Items.REDSTONE) != 1 || !hoppers.get(4).isEmpty())
            throw new AssertionError("open intake lost items " + row);
        if (enabled && (stats.get("area.wakes") - startWakes < 3 || observed.count("source") >= 35))
            throw new AssertionError("missing intake subscriptions " + counts());
        if (!output.getItem(0).is(Items.IRON_INGOT) || !supply.isEmpty() || !hoppers.get(0).isEmpty()
                || !hoppers.get(1).isEmpty() || sink.getItem(1).getCount() != 64) throw new AssertionError("lost transfer " + row);
        if (enabled && (bodies != 1 || Arrays.stream(visits).anyMatch(count -> count > 60))) throw new AssertionError(counts());
    }

    String counts() { return " transfers=" + Arrays.toString(visits) + " hopperBodies=" + bodies + " sources=" + observed.count("source") + index; }
}
