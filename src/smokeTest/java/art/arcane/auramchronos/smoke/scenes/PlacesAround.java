package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/** Hives and workplaces at the edge of the reach, above, below and across chunks, found nearest first or in the game's order. */
final class PlacesAround implements Scene {
    @Override public String mod() { return "minecraft"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        for (int up : new int[]{0, 9, 17, 40}) {
            put(world, middle.offset(up / 3, up, -7), Blocks.BEE_NEST);
            put(world, middle.offset(-10, up, 9), Blocks.COMPOSTER);
            put(world, middle.offset(12, up, 12), Blocks.LECTERN);
        }
    }

    private static void put(ServerLevel world, BlockPos pos, Block block) { world.setBlock(pos, block.defaultBlockState(), 3); }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < 20) return null;
        var places = world.getPoiManager();
        var seen = new ArrayList<Object>();
        for (int distance : new int[]{0, 7, 10, 18, 48}) for (var from : List.of(middle, middle.above(17), middle.below(12))) {
            seen.add(places.getCountInRange(kind -> true, from, distance, PoiManager.Occupancy.ANY));
            seen.add(places.findClosest(kind -> kind.is(PoiTypes.BEE_NEST), from, distance, PoiManager.Occupancy.HAS_SPACE).map(pos -> pos.subtract(middle).toShortString()).orElse("none"));
            seen.add(places.findAll(kind -> true, pos -> true, from, distance, PoiManager.Occupancy.HAS_SPACE).map(pos -> pos.subtract(middle).toShortString()).toList());
        }
        // Counting is not enough. Twelve places have to be there at all.
        if (places.getCountInRange(kind -> true, middle.above(20), 48, PoiManager.Occupancy.ANY) != 12) throw new AssertionError("Places are missing: " + seen);
        return "found the same places, " + Integer.toHexString(seen.toString().hashCode());
    }
}
