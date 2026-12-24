package art.arcane.auramchronos.smoke;

import mekanism.common.content.network.transmitter.LogisticalTransporterBase;
import mekanism.common.lib.transmitter.ConnectionType;
import mekanism.common.tile.transmitter.TileEntityTransmitter;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Mekanism transporters in a loop that carry mixed goods from a few barrels to many, most of which are full. */
final class LoadPipes {
    private static final List<Item> GOODS = List.of(Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.REDSTONE, Items.LAPIS_LAZULI, Items.COAL);
    private static final int WIDTH = 12, DEPTH = 4, SOURCES = 4;

    private final ServerLevel world;
    private final BlockPos origin;
    private final int seed;
    private final List<BlockPos> pipes = new ArrayList<>();
    private int round;
    final Map<Item, Long> supplied = new HashMap<>(), collected = new HashMap<>();

    LoadPipes(ServerLevel world, BlockPos origin, int seed) {
        this.world = world;
        this.origin = origin;
        this.seed = seed;
        for (int x = 0; x < WIDTH; x++) for (int z = 0; z < DEPTH; z += DEPTH - 1) pipes.add(origin.offset(x, 0, z));
        for (int z = 1; z < DEPTH - 1; z++) for (int x = 0; x < WIDTH; x += WIDTH - 1) pipes.add(origin.offset(x, 0, z));
    }

    private Container barrel(int index) { return (Container) world.getBlockEntity(pipes.get(index).above()); }
    private int barrels() { return WIDTH * 2; }
    // Two more take goods now and then. The rest have been full for a long time.
    private boolean open(int index) { return index >= SOURCES && index % 7 == 5; }

    void build() {
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("mekanism", "elite_logistical_transporter"));
        for (int index = 0; index < barrels(); index++) world.setBlock(pipes.get(index).above(), Blocks.BARREL.defaultBlockState(), 3);
        for (var pos : pipes) world.setBlock(pos, block.defaultBlockState(), 3);
        for (int index = 0; index < SOURCES; index++) transporter(index).setConnectionTypeRaw(Direction.UP, ConnectionType.PULL);
        for (int index = SOURCES; index < barrels(); index++) if (!open(index))
            for (int slot = 0; slot < 27; slot++) barrel(index).setItem(slot, new ItemStack(Items.STONE, 64));
    }

    private LogisticalTransporterBase transporter(int index) {
        return (LogisticalTransporterBase) ((TileEntityTransmitter) world.getBlockEntity(pipes.get(index))).getTransmitter();
    }

    void feed() {
        round++;
        for (int index = 0; index < SOURCES; index++) {
            var source = barrel(index);
            for (int slot = 0; slot < source.getContainerSize(); slot++) if (source.getItem(slot).isEmpty()) {
                var good = GOODS.get(Math.floorMod(round + slot + index + seed, GOODS.size()));
                supplied.merge(good, 16L, Long::sum);
                source.setItem(slot, new ItemStack(good, 16));
            }
        }
        for (int index = SOURCES; index < barrels(); index++) if (open(index)) {
            var target = barrel(index);
            for (int slot = 0; slot < target.getContainerSize(); slot++) {
                var stack = target.getItem(slot);
                if (stack.isEmpty()) continue;
                collected.merge(stack.getItem(), (long) stack.getCount(), Long::sum);
                target.setItem(slot, ItemStack.EMPTY);
            }
        }
    }

    long moved() { return collected.values().stream().mapToLong(count -> count).sum(); }

    /** Everything supplied is in a barrel, on its way through a transporter, or was collected. */
    List<String> balance() {
        var held = new HashMap<Item, Long>(collected);
        for (int index = 0; index < barrels(); index++) for (int slot = 0; slot < 27; slot++) count(held, barrel(index).getItem(slot));
        for (int index = 0; index < pipes.size(); index++) for (var stack : transporter(index).getTransit()) count(held, stack.itemStack);
        var wrong = new ArrayList<String>();
        for (var item : GOODS) {
            long in = supplied.getOrDefault(item, 0L), out = held.getOrDefault(item, 0L);
            if (in != out) wrong.add("transporters " + seed + " " + item + ": " + in + " entered, " + out + " accounted for");
        }
        return wrong;
    }

    private static void count(Map<Item, Long> book, ItemStack stack) { if (!stack.isEmpty()) book.merge(stack.getItem(), (long) stack.getCount(), Long::sum); }
}
