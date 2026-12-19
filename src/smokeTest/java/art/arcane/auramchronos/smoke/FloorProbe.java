package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.mixin.minecraft.ChronosChunkAccess;
import art.arcane.auramchronos.mixin.minecraft.ChronosRegionAccess;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;

public final class FloorProbe {
    public static final boolean ENABLED = Boolean.getBoolean("lab.floorProbe");
    private static final int[] EAST = {0, -1, 1, 0, -1, 1, -1, 1};
    private static final int[] SOUTH = {1, 0, 0, -1, -1, -1, 1, 1};
    private int calls, context, edge, conflict, clear, mismatch, closed, crossChunk;
    private long screenNanos, clearNanos, otherNanos, compareNanos;
    private String firstDifference;

    public int expand(PathNavigationRegion region, Int2ObjectMap<Node> nodes, Long2ObjectMap<BlockPathTypes> cache,
                      boolean adult, Node[] neighbors, Node center, Operation<Integer> original) {
        long start = System.nanoTime();
        calls++;
        int mask = -1;
        if (!adult || center.type != BlockPathTypes.WALKABLE || center.costMalus != 0
                || region.getClass() != PathNavigationRegion.class) context++;
        else if (!clearFloor((ChronosRegionAccess) region, center)) edge++;
        else {
            mask = predict(nodes, cache, center);
            if (mask < 0) conflict++;
        }
        long before = System.nanoTime();
        int count = original.call(neighbors, center);
        long after = System.nanoTime();
        screenNanos += before - start;
        if (mask < 0) otherNanos += after - before;
        else {
            clear++;
            clearNanos += after - before;
            closed += Integer.bitCount(mask);
            if ((center.x - 2 >> 4) != (center.x + 2 >> 4) || (center.z - 2 >> 4) != (center.z + 2 >> 4)) crossChunk++;
            String reason = compare(nodes, cache, center, neighbors, count, mask);
            if (reason != null) {
                mismatch++;
                if (firstDifference == null) firstDifference = reason + " at " + center.asBlockPos();
            }
            compareNanos += System.nanoTime() - after;
        }
        return count;
    }

    private static boolean clearFloor(ChronosRegionAccess region, Node center) {
        var world = region.auramchronos$world();
        if (center.y <= world.getMinBuildHeight() || center.y + 2 >= world.getMaxBuildHeight()) return false;
        var chunks = region.auramchronos$chunks();
        var floor = Blocks.SMOOTH_STONE.defaultBlockState();
        var air = Blocks.AIR.defaultBlockState();
        for (int west = center.x - 2; west <= center.x + 2; west = (west | 15) + 1) {
            int column = (west >> 4) - region.auramchronos$centerX();
            if (column < 0 || column >= chunks.length) return false;
            for (int north = center.z - 2; north <= center.z + 2; north = (north | 15) + 1) {
                int row = (north >> 4) - region.auramchronos$centerZ();
                if (row < 0 || row >= chunks[column].length || !(chunks[column][row] instanceof LevelChunk chunk)
                        || chunk.getClass() != LevelChunk.class || chunk.getLevel() != world
                        || chunk.getPos().x != (west >> 4) || chunk.getPos().z != (north >> 4)
                        || !((ChronosChunkAccess) chunk).auramchronos$loaded()) return false;
                var lower = chunk.getSection(chunk.getSectionIndex(center.y - 1));
                var upper = chunk.getSection(chunk.getSectionIndex(center.y + 2));
                if (lower.getClass() != LevelChunkSection.class || upper.getClass() != LevelChunkSection.class) return false;
                var feet = (center.y & 15) == 0 ? upper : lower;
                var head = (center.y + 1 & 15) <= 1 ? upper : lower;
                int east = Math.min(west | 15, center.x + 2), south = Math.min(north | 15, center.z + 2);
                for (int blockZ = north; blockZ <= south; blockZ++) {
                    for (int blockX = west; blockX <= east; blockX++) {
                        int localX = blockX & 15, localZ = blockZ & 15;
                        if (lower.getBlockState(localX, center.y - 1 & 15, localZ) != floor
                                || feet.getBlockState(localX, center.y & 15, localZ) != air
                                || head.getBlockState(localX, center.y + 1 & 15, localZ) != air
                                || upper.getBlockState(localX, center.y + 2 & 15, localZ) != air) return false;
                    }
                }
            }
        }
        return true;
    }

    private static int predict(Int2ObjectMap<Node> nodes, Long2ObjectMap<BlockPathTypes> cache, Node center) {
        var above = cache.get(BlockPos.asLong(center.x, center.y + 1, center.z));
        var current = cache.get(BlockPos.asLong(center.x, center.y, center.z));
        if (above != null && above != BlockPathTypes.OPEN || current != null && current != BlockPathTypes.WALKABLE) return -1;
        int mask = 0;
        for (int index = 0; index < EAST.length; index++) {
            int east = center.x + EAST[index], south = center.z + SOUTH[index];
            var type = cache.get(BlockPos.asLong(east, center.y, south));
            if (type != null && type != BlockPathTypes.WALKABLE) return -1;
            Node node = nodes.get(Node.createHash(east, center.y, south));
            if (node == null) continue;
            if (node.x != east || node.y != center.y || node.z != south || node.costMalus != 0) return -1;
            if (node.closed) mask |= 1 << index;
        }
        return mask;
    }

    private static String compare(Int2ObjectMap<Node> nodes, Long2ObjectMap<BlockPathTypes> cache, Node center,
                                  Node[] neighbors, int count, int mask) {
        if (cache.get(BlockPos.asLong(center.x, center.y + 1, center.z)) != BlockPathTypes.OPEN
                || cache.get(BlockPos.asLong(center.x, center.y, center.z)) != BlockPathTypes.WALKABLE) return "center";
        if (count != EAST.length - Integer.bitCount(mask)) return "count";
        int position = 0;
        for (int index = 0; index < EAST.length; index++) {
            int east = center.x + EAST[index], south = center.z + SOUTH[index];
            Node node = nodes.get(Node.createHash(east, center.y, south));
            if (node == null || node.x != east || node.y != center.y || node.z != south) return "position";
            if (node.type != BlockPathTypes.WALKABLE || node.costMalus != 0
                    || cache.get(BlockPos.asLong(east, center.y, south)) != BlockPathTypes.WALKABLE) return "classification";
            if (node.closed != ((mask & 1 << index) != 0)) return "closed";
            if (!node.closed && node != neighbors[position++]) return "order";
        }
        return null;
    }
}
