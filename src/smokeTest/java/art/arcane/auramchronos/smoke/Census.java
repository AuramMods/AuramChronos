package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.ForgeCapabilities;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What one mob or one machine of every kind costs the server each turn, so the next patch starts from a number. */
public final class Census {
    /** Turns of one kind, in nanoseconds. A program that takes the core away spoils a few of them, not the middle. */
    private static final class Turns {
        long[] spent = new long[128];
        int count;
        void add(long nanos) {
            if (count == spent.length) spent = Arrays.copyOf(spent, count * 2);
            spent[count++] = nanos;
        }
    }

    private static final Map<String, Turns> MOBS = new HashMap<>(), MACHINES = new HashMap<>();
    static boolean counting;

    private Census() {}

    public static void mob(Entity entity, long nanos) {
        if (counting && !(entity instanceof net.minecraft.world.entity.player.Player)) MOBS.computeIfAbsent(EntityType.getKey(entity.getType()).toString(), ignored -> new Turns()).add(nanos);
    }

    public static void machine(BlockEntity machine, long nanos) {
        if (counting) MACHINES.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(machine.getBlockState().getBlock()).toString(), ignored -> new Turns()).add(nanos);
    }

    /** The dearest kinds first. The mean leaves out the slowest one turn in fifty, which are listed beside it. */
    private static Map<String, Object> ranked(Map<String, Turns> all) {
        var rows = new ArrayList<Map.Entry<String, double[]>>();
        all.forEach((name, turns) -> {
            var sorted = Arrays.copyOf(turns.spent, turns.count);
            Arrays.sort(sorted);
            int kept = Math.max(1, sorted.length - sorted.length / 50);
            double total = 0;
            for (int index = 0; index < kept; index++) total += sorted[index];
            rows.add(Map.entry(name, new double[]{total / kept / 1000, sorted[sorted.length / 2] / 1000.0, sorted[sorted.length - 1] / 1000.0, sorted.length}));
        });
        rows.sort(Comparator.comparingDouble(row -> -row.getValue()[0]));
        var result = new LinkedHashMap<String, Object>();
        for (var row : rows) result.put(row.getKey(), Map.of("mean", row.getValue()[0], "median", row.getValue()[1], "worst", row.getValue()[2], "turns", row.getValue()[3]));
        return result;
    }

    static Map<String, Object> mobs() { return ranked(MOBS); }
    static Map<String, Object> machines() { return ranked(MACHINES); }

    // Things most machines take. One that needs something else stands idle, which is how most machines spend their day.
    private static final List<Item> GOODS = List.of(Items.IRON_INGOT, Items.COAL, Items.COBBLESTONE, Items.OAK_LOG, Items.REDSTONE, Items.WHEAT, Items.RAW_IRON, Items.BONE_MEAL);

    /** Every block in the pack that does something each turn. */
    static List<BlockState> tickers(ServerLevel world, BlockPos test) {
        var found = new ArrayList<BlockState>();
        for (Block block : BuiltInRegistries.BLOCK) {
            var state = block.defaultBlockState();
            if (!(block instanceof EntityBlock maker)) continue;
            try {
                var machine = maker.newBlockEntity(test, state);
                if (machine != null && state.getTicker(world, machine.getType()) != null) found.add(state);
            } catch (Throwable problem) {
                // Some blocks only work as part of something bigger.
            }
        }
        return found;
    }

    static void place(ServerLevel world, BlockPos pos, BlockState state) {
        world.setBlock(pos, state, 2 | 16);
    }

    static void feed(ServerLevel world, BlockPos pos, int round) {
        var machine = world.getBlockEntity(pos);
        if (machine == null) return;
        for (var side : new Direction[]{null, Direction.UP, Direction.DOWN, Direction.NORTH}) {
            machine.getCapability(ForgeCapabilities.ENERGY, side).ifPresent(power -> power.receiveEnergy(100_000, false));
            machine.getCapability(ForgeCapabilities.ITEM_HANDLER, side).ifPresent(items -> {
                var stack = new ItemStack(GOODS.get(round % GOODS.size()), 8);
                for (int slot = 0; slot < Math.min(items.getSlots(), 12) && !stack.isEmpty(); slot++) stack = items.insertItem(slot, stack, false);
            });
        }
    }

    static void clear(ServerLevel world, BlockPos pos) {
        world.removeBlockEntity(pos);
        world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
    }
}
