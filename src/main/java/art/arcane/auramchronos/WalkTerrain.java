package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.ChronosChunkAccess;
import art.arcane.auramchronos.mixin.minecraft.ChronosRegionAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.Arrays;

import static art.arcane.auramchronos.api.WalkSearch.*;

final class WalkTerrain {
    private static final int RADIUS = 31, WIDTH = 2 * RADIUS + 1;
    private final Point corner;
    private final long[] sources = new long[5 * 5 * 3];
    private final byte[] columns = new byte[WIDTH * WIDTH];

    WalkTerrain(ServerLevel world, Point origin, PathNavigationRegion region) {
        corner = new Point(origin.east() - RADIUS, origin.height(), origin.south() - RADIUS);
        Arrays.fill(columns, UNKNOWN);
        if (corner.height() <= world.getMinBuildHeight() || corner.height() + 3 >= world.getMaxBuildHeight()) return;
        int index = 0;
        for (int south = corner.south() >> 4; south <= (corner.south() + WIDTH - 1) >> 4; south++) {
            for (int east = corner.east() >> 4; east <= (corner.east() + WIDTH - 1) >> 4; east++, index += 3) {
                LevelChunk chunk = region == null ? world.getChunkSource().getChunkNow(east, south)
                        : existing((ChronosRegionAccess) region, world, east, south);
                if (chunk == null || chunk.getClass() != LevelChunk.class || chunk.getLevel() != world
                        || !((ChronosChunkAccess) chunk).auramchronos$loaded()
                        || chunk.getPos().x != east || chunk.getPos().z != south) continue;
                read(chunk, index, east << 4, south << 4);
            }
        }
    }

    private static LevelChunk existing(ChronosRegionAccess region, ServerLevel world, int east, int south) {
        int column = east - region.auramchronos$centerX(), row = south - region.auramchronos$centerZ();
        var chunks = region.auramchronos$chunks();
        return region.auramchronos$world() == world && column >= 0 && column < chunks.length
                && row >= 0 && row < chunks[column].length && chunks[column][row] instanceof LevelChunk chunk ? chunk : null;
    }

    private void read(LevelChunk chunk, int index, int west, int north) {
        int height = corner.height();
        var lower = chunk.getSection(chunk.getSectionIndex(height - 1));
        var upper = chunk.getSection(chunk.getSectionIndex(height + 3));
        if (lower.getClass() != LevelChunkSection.class || upper.getClass() != LevelChunkSection.class) return;
        sources[index] = ((Lifetime) chunk).auramchronos$chronosLifetime();
        sources[index + 1] = ((Lifetime) lower).auramchronos$chronosLifetime();
        sources[index + 2] = ((Lifetime) upper).auramchronos$chronosLifetime();
        int boundX = Math.min(west + 16, corner.east() + WIDTH), boundZ = Math.min(north + 16, corner.south() + WIDTH);
        var feet = (height & 15) == 0 ? upper : lower;
        var head = (height + 1 & 15) <= 1 ? upper : lower;
        var above = (height + 2 & 15) <= 2 ? upper : lower;
        var air = Blocks.AIR.defaultBlockState();
        for (int south = Math.max(north, corner.south()); south < boundZ; south++) {
            for (int east = Math.max(west, corner.east()); east < boundX; east++) {
                int localX = east & 15, localZ = south & 15;
                if (!solid(lower.getBlockState(localX, height - 1 & 15, localZ))
                        || above.getBlockState(localX, height + 2 & 15, localZ) != air
                        || upper.getBlockState(localX, height + 3 & 15, localZ) != air) continue;
                var bottom = feet.getBlockState(localX, height & 15, localZ);
                var top = head.getBlockState(localX, height + 1 & 15, localZ);
                int cell = (south - corner.south()) * WIDTH + east - corner.east();
                if (bottom == air && top == air) columns[cell] = FLOOR;
                else if (bottom == Blocks.COMPOSTER.defaultBlockState() && top == air) columns[cell] = STEP;
                else if (solid(bottom) && solid(top)) columns[cell] = WALL;
            }
        }
    }

    private static boolean solid(BlockState state) {
        return state == Blocks.SMOOTH_STONE.defaultBlockState() || state == Blocks.STONE.defaultBlockState();
    }

    Terrain copy() { return new Terrain(corner, WIDTH, WIDTH, columns); }

    boolean matches(WalkTerrain other) {
        return corner.equals(other.corner) && Arrays.equals(sources, other.sources) && Arrays.equals(columns, other.columns);
    }
}
