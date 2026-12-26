package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Finds blocks in a box without reading all of it. Every section of 16 blocks keeps a short list of what it is made of,
 * so most of them can be passed over at once. Nothing is remembered between calls. When a chunk is not loaded or the
 * world maps blocks in its own way, every method here says it cannot tell, and the caller has to look for itself.
 */
public final class Ground {
    /** The order in which the game walks a box: along x, then up, then along z. */
    private static final Comparator<BlockPos> WALK = Comparator.<BlockPos>comparingInt(BlockPos::getZ).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getX);

    private interface Visitor { boolean section(LevelChunk chunk, LevelChunkSection section, int baseX, int baseY, int baseZ); }

    private Ground() {}

    @Nullable private static ServerLevel world(Level level) {
        return level instanceof ServerLevel world && world.getServer().isSameThread() && !world.isDebug() && !Compat.planet(world) ? world : null;
    }

    /** Visits every section that touches the box and may hold a wanted block. False when some of the box is not loaded. */
    private static boolean sections(ServerLevel world, BlockPos low, BlockPos high, Predicate<BlockState> wanted, Visitor visitor) {
        int bottom = Math.max(low.getY(), world.getMinBuildHeight()), top = Math.min(high.getY(), world.getMaxBuildHeight() - 1);
        for (int x = low.getX() >> 4; x <= high.getX() >> 4; x++) for (int z = low.getZ() >> 4; z <= high.getZ() >> 4; z++) {
            var chunk = world.getChunkSource().getChunkNow(x, z);
            if (chunk == null) return false;
            for (int y = bottom >> 4; y <= top >> 4; y++) {
                var section = chunk.getSection(chunk.getSectionIndexFromSectionY(y));
                if (!section.hasOnlyAir() && section.maybeHas(wanted) && !visitor.section(chunk, section, x << 4, y << 4, z << 4)) return true;
            }
        }
        return true;
    }

    private static BlockPos low(BlockPos from, BlockPos to) { return new BlockPos(Math.min(from.getX(), to.getX()), Math.min(from.getY(), to.getY()), Math.min(from.getZ(), to.getZ())); }
    private static BlockPos high(BlockPos from, BlockPos to) { return new BlockPos(Math.max(from.getX(), to.getX()), Math.max(from.getY(), to.getY()), Math.max(from.getZ(), to.getZ())); }

    /** Whether no block of this kind is in the box. False also means that this cannot tell. The kind must not include air. */
    public static boolean none(Level level, BlockPos from, BlockPos to, Predicate<BlockState> wanted) {
        var world = world(level);
        boolean[] maybe = new boolean[1];
        return world != null && sections(world, low(from, to), high(from, to), wanted, (chunk, section, x, y, z) -> {
            maybe[0] = true;
            return false;
        }) && !maybe[0];
    }

    /** Every block of this kind in the box, in the order the game would come across them, or null when this cannot tell. */
    @Nullable public static List<BlockPos> all(Level level, BlockPos from, BlockPos to, Predicate<BlockState> wanted) {
        var world = world(level);
        if (world == null) return null;
        BlockPos low = low(from, to), high = high(from, to);
        var found = new ArrayList<BlockPos>();
        boolean loaded = sections(world, low, high, wanted, (chunk, section, baseX, baseY, baseZ) -> {
            BlockState last = null;
            boolean matches = false;
            for (int y = Math.max(low.getY(), baseY); y <= Math.min(high.getY(), baseY + 15); y++)
                for (int z = Math.max(low.getZ(), baseZ); z <= Math.min(high.getZ(), baseZ + 15); z++)
                    for (int x = Math.max(low.getX(), baseX); x <= Math.min(high.getX(), baseX + 15); x++) {
                        var state = section.getBlockState(x & 15, y & 15, z & 15);
                        // Neighbours are mostly the same block.
                        if (state != last) matches = wanted.test(last = state);
                        if (matches) found.add(new BlockPos(x, y, z));
                    }
            return true;
        });
        if (!loaded) return null;
        found.sort(WALK);
        return found;
    }

    /** Every place in the box with a block entity, in the same order, or null when this cannot tell. */
    @Nullable public static List<BlockPos> holders(Level level, BlockPos from, BlockPos to) {
        var world = world(level);
        if (world == null) return null;
        BlockPos low = low(from, to), high = high(from, to);
        var found = new ArrayList<BlockPos>();
        for (int x = SectionPos.blockToSectionCoord(low.getX()); x <= SectionPos.blockToSectionCoord(high.getX()); x++)
            for (int z = SectionPos.blockToSectionCoord(low.getZ()); z <= SectionPos.blockToSectionCoord(high.getZ()); z++) {
                var chunk = world.getChunkSource().getChunkNow(x, z);
                if (chunk == null) return null;
                // This includes the ones the game has not built yet.
                for (var pos : chunk.getBlockEntitiesPos()) if (pos.getX() >= low.getX() && pos.getX() <= high.getX() && pos.getY() >= low.getY() && pos.getY() <= high.getY()
                        && pos.getZ() >= low.getZ() && pos.getZ() <= high.getZ()) found.add(pos.immutable());
            }
        found.sort(WALK);
        return found;
    }
}
