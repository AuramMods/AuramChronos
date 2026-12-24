package art.arcane.auramchronos.smoke;

import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.qnb.QuantumBridgeBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.parts.automation.IOBusPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One small AE2 network that pulls mixed goods out of barrels and pushes others into them. */
final class LoadGrid {
    private static final List<Item> GOODS = List.of(Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.REDSTONE, Items.LAPIS_LAZULI,
            Items.COAL, Items.QUARTZ, Items.BRICK, Items.CLAY_BALL, Items.STRING, Items.LEATHER, Items.PAPER);
    private static final int LANES = 4;

    private final ServerLevel store, floor;
    private final BlockPos origin;
    private final int seed;
    private final List<IOBusPart> buses = new ArrayList<>();
    private DriveBlockEntity drive;
    private QuantumBridgeBlockEntity far;
    final java.util.Set<Integer> readings = new java.util.TreeSet<>();
    private ItemStack pair;
    private int round, misread, lastRead, steady;
    private final int[] signals = new int[6];
    final Map<Item, Long> supplied = new HashMap<>(), collected = new HashMap<>();

    /** The store holds the drive. When it is another dimension from the floor, a quantum bridge joins the two. */
    LoadGrid(ServerLevel store, ServerLevel floor, BlockPos origin, int seed) {
        this.store = store;
        this.floor = floor;
        this.origin = origin;
        this.seed = seed;
    }

    private static ItemStack item(String id) { return new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("ae2", id))); }

    private static BlockEntity place(ServerLevel world, BlockPos pos, String id) {
        world.setBlock(pos, BuiltInRegistries.BLOCK.get(new ResourceLocation("ae2", id)).defaultBlockState(), 3);
        return world.getBlockEntity(pos);
    }

    private QuantumBridgeBlockEntity ring(ServerLevel world, BlockPos center) {
        for (var pos : BlockPos.betweenClosed(center.offset(-1, -1, 0), center.offset(1, 1, 0))) if (!pos.equals(center)) place(world, pos.immutable(), "quantum_ring");
        return (QuantumBridgeBlockEntity) place(world, center, "quantum_link");
    }

    void build() {
        var storage = origin.west();
        if (store != floor) {
            var center = origin.west(2);
            var near = ring(floor, center);
            far = ring(store, center);
            pair = item("quantum_entangled_singularity");
            QuantumBridgeBlockEntity.assignFrequency(pair);
            near.getInternalInventory().setItemDirect(0, pair.copy());
            far.getInternalInventory().setItemDirect(0, pair.copy());
            storage = center.east(2);
            place(store, center.west(2), "creative_energy_cell");
        }
        drive = (DriveBlockEntity) place(store, storage, "drive");
        for (int cell = 0; cell < 8; cell++) drive.getInternalInventory().setItemDirect(cell, item("item_storage_cell_64k"));
        for (int cell = 8; cell < 10; cell++) drive.getInternalInventory().setItemDirect(cell, item("fluid_storage_cell_64k"));
        place(floor, origin.east(LANES), "creative_energy_cell");
        for (int lane = 0; lane < LANES; lane++) {
            var pos = origin.east(lane);
            PartHelper.setPart(floor, pos, null, null, (IPartItem<?>) item("fluix_glass_cable").getItem());
            floor.setBlock(pos.above(), Blocks.BARREL.defaultBlockState(), 3);
            bus(pos, Direction.UP, "import_bus", lane);
            if (lane == LANES - 1) continue;
            floor.setBlock(pos.below(), Blocks.BARREL.defaultBlockState(), 3);
            bus(pos, Direction.DOWN, "export_bus", lane);
        }
        // Only the few that are read. On every network they would make the original look slower than it usually is.
        if (metered()) floor.setBlock(meter(), Blocks.COMPARATOR.defaultBlockState().setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.WEST), 3);
        // Most of each target is taken up, so an export has to look for the few places that fit.
        for (int lane = 0; lane < LANES - 1; lane++) for (int slot = 0; slot < 20; slot++) target(lane).setItem(slot, new ItemStack(Items.STONE, 64));
    }

    private void bus(BlockPos pos, Direction side, String id, int lane) {
        var part = (IOBusPart) PartHelper.setPart(floor, pos, side, null, (IPartItem<?>) item(id).getItem());
        if (part == null) throw new AssertionError(id + " at " + pos);
        // Items on every lane, with a fluid beside them so both kinds of key are searched for.
        for (int slot = 0; slot < 6; slot++) part.getConfig().setStack(slot * 2, new GenericStack(good(lane + slot), 1));
        part.getConfig().setStack(13, new GenericStack(AEFluidKey.of(net.minecraft.world.level.material.Fluids.WATER), 1));
        for (int card = 0; card < 3; card++) if (!part.getUpgrades().addItems(item("speed_card")).isEmpty()) throw new AssertionError("Speed card");
        buses.add(part);
    }

    private AEKey good(int index) { return AEItemKey.of(GOODS.get(Math.floorMod(index + seed, GOODS.size()))); }
    private Container source(int lane) { return (Container) floor.getBlockEntity(origin.east(lane).above()); }
    private Container target(int lane) { return (Container) floor.getBlockEntity(origin.east(lane).below()); }

    boolean joined() { return drive.getMainNode().getGrid() == buses.get(0).getMainNode().getGrid(); }

    boolean ready() { return drive.getMainNode().isActive() && buses.stream().allMatch(bus -> bus.getMainNode().isActive()); }

    boolean metered() { return seed > 0 && seed < 9; }

    private BlockPos meter() { return origin.east(LANES).above(); }

    /** The comparator beside the last source shows a level that source had in the last few turns, or it missed a change. */
    void read(int turn) {
        // Without the turns just before this one there is nothing to compare a comparator's delay with.
        steady = turn == lastRead + 1 ? steady + 1 : 0;
        lastRead = turn;
        signals[turn % signals.length] = net.minecraft.world.inventory.AbstractContainerMenu.getRedstoneSignalFromContainer(source(LANES - 1));
        int shown = ((net.minecraft.world.level.block.entity.ComparatorBlockEntity) floor.getBlockEntity(meter())).getOutputSignal();
        if (steady < signals.length) return;
        if (java.util.Arrays.stream(signals).noneMatch(signal -> signal == shown)) misread++;
        else readings.add(shown);
    }

    void feed() {
        round++;
        for (int lane = 0; lane < LANES; lane++) {
            var source = source(lane);
            for (int slot = 0; slot < source.getContainerSize(); slot++) {
                if (!source.getItem(slot).isEmpty()) continue;
                // The first few slots hold something no bus wants, so finding work takes a look past them.
                var stack = slot < 6 ? new ItemStack(Items.STONE) : new ItemStack(((AEItemKey) good(lane + Math.floorMod(round + slot, 6))).getItem(), 16);
                if (slot >= 6) supplied.merge(stack.getItem(), 16L, Long::sum);
                source.setItem(slot, stack);
            }
            if (lane == LANES - 1) continue;
            var target = target(lane);
            for (int slot = 20; slot < target.getContainerSize(); slot++) {
                var stack = target.getItem(slot);
                if (stack.getCount() < 32) continue;
                collected.merge(stack.getItem(), (long) stack.getCount(), Long::sum);
                target.setItem(slot, ItemStack.EMPTY);
            }
        }
    }

    /** Pulls the paired singularity out of the far ring, or puts it back. */
    void link(boolean joined) { far.getInternalInventory().setItemDirect(0, joined ? pair.copy() : ItemStack.EMPTY); }

    long moved() { return collected.values().stream().mapToLong(count -> count).sum(); }

    /** Everything put in a barrel is still in a barrel, in the network, or was collected. */
    List<String> balance() {
        var held = new HashMap<Item, Long>(collected);
        for (int lane = 0; lane < LANES; lane++) {
            count(held, source(lane));
            if (lane < LANES - 1) count(held, target(lane));
        }
        for (int cell = 0; cell < 8; cell++) {
            var inventory = drive.getCellInventory(cell);
            if (inventory != null) for (var entry : inventory.getAvailableStacks())
                if (entry.getKey() instanceof AEItemKey key) held.merge(key.getItem(), entry.getLongValue(), Long::sum);
        }
        held.remove(Items.STONE);
        var wrong = new ArrayList<String>();
        if (misread > 0) wrong.add("grid " + seed + " comparator was wrong on " + misread + " turns");
        for (var item : GOODS) {
            long in = supplied.getOrDefault(item, 0L), out = held.getOrDefault(item, 0L);
            if (in != out) wrong.add("grid " + seed + " " + item + ": " + in + " entered, " + out + " accounted for");
        }
        return wrong;
    }

    private static void count(Map<Item, Long> book, Container container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            var stack = container.getItem(slot);
            if (!stack.isEmpty()) book.merge(stack.getItem(), (long) stack.getCount(), Long::sum);
        }
    }
}
