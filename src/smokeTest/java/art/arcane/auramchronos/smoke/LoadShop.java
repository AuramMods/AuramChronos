package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Machines from the rest of the pack, fed through the sides any pipe would use. */
final class LoadShop {
    private static final int PER_CHUNK = 36, FLOOR = LoadArena.FLOOR;
    private static final List<String> BLOCKS = List.of(
            "mekanism:enrichment_chamber", "mekanism:crusher", "mekanism:energized_smelter", "mekanism:precision_sawmill",
            "mekanism:basic_enriching_factory", "mekanism:elite_smelting_factory",
            "nuclearcraft:manufactory", "nuclearcraft:alloy_furnace", "nuclearcraft:pressurizer", "nuclearcraft:rock_crusher",
            "nuclearcraft:electric_furnace", "nuclearcraft:separator", "nuclearcraft:decay_hastener", "nuclearcraft:assembler",
            "enderio:sag_mill", "enderio:alloy_smelter", "enderio:slice_and_splice", "enderio:primitive_alloy_smelter",
            "industrialforegoing:dissolution_chamber", "industrialforegoing:resourceful_furnace", "industrialforegoing:sludge_refiner",
            "pneumaticcraft:assembly_controller", "farmersdelight:cooking_pot", "minecraft:blast_furnace",
            "integrateddynamics:squeezer", "ae2:inscriber", "create:depot");
    // Things most of these machines take, and a few that none of them do. A blocked machine is an ordinary sight.
    private static final List<Item> GOODS = List.of(Items.IRON_INGOT, Items.RAW_IRON, Items.COAL, Items.COBBLESTONE, Items.GOLD_ORE, Items.OAK_LOG,
            Items.QUARTZ, Items.LAPIS_LAZULI, Items.STONE, Items.SAND, Items.BLAZE_ROD, Items.FEATHER, Items.REDSTONE, Items.DIAMOND);

    private record Unit(BlockEntity machine, String type, List<IItemHandler> sides) {}
    private final List<Unit> units = new ArrayList<>();
    private final List<String> types = new ArrayList<>();
    private int round;
    long made;

    LoadShop() {
        for (var id : BLOCKS) if (BuiltInRegistries.BLOCK.containsKey(new ResourceLocation(id))) types.add(id);
    }

    static ChunkPos chunk(BlockPos corner, int group) { return new ChunkPos((corner.getX() >> 4) + group % 8 * 2, (corner.getZ() >> 4) + group / 8 * 2); }
    static int groups(int count) { return (count + PER_CHUNK - 1) / PER_CHUNK; }

    void build(ServerLevel world, BlockPos corner, int count) {
        for (int index = 0; index < count && !types.isEmpty(); index++) {
            var home = chunk(corner, index / PER_CHUNK);
            int place = index % PER_CHUNK;
            var pos = new BlockPos(home.getMinBlockX() + 1 + place % 6 * 2, FLOOR, home.getMinBlockZ() + 1 + place / 6 * 2);
            var type = types.get(index % types.size());
            world.setBlock(pos, BuiltInRegistries.BLOCK.get(new ResourceLocation(type)).defaultBlockState(), 3);
            var machine = world.getBlockEntity(pos);
            if (machine == null) continue;
            var sides = new ArrayList<IItemHandler>();
            for (var side : new Direction[]{null, Direction.UP, Direction.NORTH, Direction.EAST, Direction.WEST, Direction.SOUTH})
                machine.getCapability(ForgeCapabilities.ITEM_HANDLER, side).ifPresent(sides::add);
            units.add(new Unit(machine, type, sides));
        }
    }

    void feed(boolean supply) {
        round++;
        for (int index = round % 20; index < units.size(); index += 20) {
            var unit = units.get(index);
            for (var side : new Direction[]{null, Direction.DOWN, Direction.UP})
                unit.machine.getCapability(ForgeCapabilities.ENERGY, side).ifPresent(power -> power.receiveEnergy(100_000, false));
            for (var side : unit.sides) {
                // Whatever can be pulled out is a product or something stuck. Either way the slot is needed again.
                if (round % 200 < 20) for (int slot = 0; slot < side.getSlots(); slot++) made += side.extractItem(slot, 64, false).getCount();
                if (!supply) continue;
                // Half of the machines that combine things are waiting for a second ingredient that has run out.
                boolean starved = index / types.size() % 2 == 0 && (unit.type.contains("alloy") || unit.type.contains("assembler") || unit.type.contains("splice"));
                var stack = new ItemStack(starved ? Items.IRON_INGOT : GOODS.get(Math.floorMod(index * 7 + round / 200, GOODS.size())), 8);
                for (int slot = 0; slot < side.getSlots() && !stack.isEmpty(); slot++) stack = side.insertItem(slot, stack, false);
                if (stack.getCount() < 8) break;
            }
        }
    }

    Map<String, Integer> census() {
        var counts = new TreeMap<String, Integer>();
        for (var unit : units) counts.merge(unit.type, 1, Integer::sum);
        return counts;
    }

    static final Map<Class<?>, String> KINDS = new HashMap<>();
    /** The cost ranking groups block entities by who wrote them and what they are. */
    static String kind(BlockEntity machine) {
        return KINDS.computeIfAbsent(machine.getClass(), type -> {
            var id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(machine.getType());
            return "be." + (id == null ? type.getSimpleName() : id.toString());
        });
    }
}
