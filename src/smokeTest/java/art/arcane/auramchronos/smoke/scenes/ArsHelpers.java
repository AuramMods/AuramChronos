package art.arcane.auramchronos.smoke.scenes;

import com.hollingsworth.arsnouveau.api.util.SourceUtil;
import com.hollingsworth.arsnouveau.common.block.SourceBerryBush;
import com.hollingsworth.arsnouveau.common.block.tile.SourceJarTile;
import com.hollingsworth.arsnouveau.common.entity.Starbuncle;
import com.hollingsworth.arsnouveau.common.entity.statemachine.starbuncle.HarvestBerryState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/** Berries and source jars turn up as soon as they exist, at the edge of the reach and not beyond it. */
final class ArsHelpers implements Scene {
    private Starbuncle starbuncle;

    @Override public String mod() { return "ars_nouveau"; }

    private static Block block(String name) { return BuiltInRegistries.BLOCK.get(new ResourceLocation("ars_nouveau", name)); }

    @Override public void build(ServerLevel world, BlockPos middle) {
        starbuncle = (Starbuncle) Scenes.put(world, (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob>) BuiltInRegistries.ENTITY_TYPE.get(new ResourceLocation("ars_nouveau", "starbuncle")), middle);
        starbuncle.setNoAi(true);
    }

    private String berry(ServerLevel world, BlockPos pos, int age) {
        world.setBlock(pos, block("sourceberry_bush").defaultBlockState().setValue(SourceBerryBush.AGE, age), 2 | 16);
        var found = HarvestBerryState.getNearbyManaBerry(world, starbuncle);
        world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        return found == null ? "none" : found.subtract(starbuncle.blockPosition()).toShortString();
    }

    // In the full pack a jar is listed twice.
    private static String jars(ServerLevel world, BlockPos at) {
        return "jars " + SourceUtil.canTakeSource(at, world, 6).stream().map(jar -> jar.getCurrentPos().subtract(at).toShortString()).distinct().toList();
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < 20) return null;
        var at = starbuncle.blockPosition();
        var seen = new ArrayList<String>();
        seen.add(HarvestBerryState.getNearbyManaBerry(world, starbuncle) == null ? "none" : "?");
        seen.add(berry(world, at.offset(10, 3, -10), 3));
        seen.add(berry(world, at.offset(11, 0, 0), 3));
        seen.add(berry(world, at.offset(2, 0, 2), 1));
        seen.add(jars(world, at));
        world.setBlock(at.offset(-6, 2, 6), block("source_jar").defaultBlockState(), 2 | 16);
        seen.add(jars(world, at));
        ((SourceJarTile) world.getBlockEntity(at.offset(-6, 2, 6))).addSource(1000);
        seen.add(jars(world, at));
        if (!seen.equals(List.of("none", "10, 3, -10", "none", "none", "jars []", "jars []", "jars [-6, 2, 6]"))) throw new AssertionError("The helpers saw " + seen);
        return "the helpers saw " + seen;
    }
}
