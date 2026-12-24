package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayDeque;
import java.util.List;

/** Private copies of block sections, shared by every search until the section changes. */
public final class Terrain {
    private static final int KEEP = 1200;

    /** Held on the chunk itself, so a copy can never outlive or outnumber the terrain it came from. */
    public interface Source {
        Patch auramchronos$patch();
        void auramchronos$patch(Patch patch);
        int auramchronos$edits();
    }

    private record Copy(LevelChunkSection source, long writes, PalettedContainer<BlockState> states) {
        private boolean matches(LevelChunkSection live) {
            return source == live && writes == ((Inputs.SectionSource) live).auramchronos$writes() && (states == null) == live.hasOnlyAir();
        }
    }

    public static final class Patch {
        private final Copy[] sections;
        private final int edits;
        private int checked, used;

        private Patch(Copy[] sections, int edits, int now) {
            this.sections = sections;
            this.edits = edits;
            checked = used = now;
        }

        private boolean matches(LevelChunkSection[] live) {
            if (sections.length != live.length) return false;
            for (int index = 0; index < live.length; index++) if (!sections[index].matches(live[index])) return false;
            return true;
        }

        // Null states mean the whole section is air.
        private BlockState at(int section, int x, int y, int z) {
            if (section < 0 || section >= sections.length || sections[section].states == null) return Blocks.AIR.defaultBlockState();
            return sections[section].states.get(x & 15, y & 15, z & 15);
        }
    }

    private final ArrayDeque<LevelChunk> held = new ArrayDeque<>();
    private long copied;

    long copied() { return copied; }

    Patch patch(LevelChunk chunk, int now) {
        var source = (Source) chunk;
        var patch = source.auramchronos$patch();
        int edits = source.auramchronos$edits();
        // Ordinary edits count themselves. A mod that writes sections directly is noticed on the next turn.
        if (patch != null && patch.edits == edits && patch.checked == now) {
            patch.used = now;
            return patch;
        }
        var live = chunk.getSections();
        if (patch != null && patch.edits == edits && patch.matches(live)) {
            patch.checked = patch.used = now;
            return patch;
        }
        var sections = new Copy[live.length];
        for (int index = 0; index < live.length; index++) {
            var prior = patch == null || index >= patch.sections.length ? null : patch.sections[index];
            if (prior != null && prior.matches(live[index])) sections[index] = prior;
            else {
                copied++;
                sections[index] = new Copy(live[index], ((Inputs.SectionSource) live[index]).auramchronos$writes(),
                        live[index].hasOnlyAir() ? null : live[index].getStates().copy());
            }
        }
        if (patch == null) held.add(chunk);
        patch = new Patch(sections, edits, now);
        source.auramchronos$patch(patch);
        return patch;
    }

    /** Drops copies nothing has searched for a minute. */
    void sweep(int now) {
        for (int probe = Math.min(64, held.size()); probe > 0; probe--) {
            var chunk = held.poll();
            var patch = ((Source) chunk).auramchronos$patch();
            if (patch == null) continue;
            if (now - patch.used > KEEP) ((Source) chunk).auramchronos$patch(null);
            else held.add(chunk);
        }
    }

    void clear() {
        for (var chunk : held) ((Source) chunk).auramchronos$patch(null);
        held.clear();
        regions.clear();
    }

    private WorldBorder border;
    private double centerX, centerZ, size;

    // Workers read a border that stands still. It is replaced when the real one moves.
    private WorldBorder border(ServerLevel world) {
        var live = world.getWorldBorder();
        if (border == null || centerX != live.getCenterX() || centerZ != live.getCenterZ() || size != live.getSize()) {
            border = new WorldBorder();
            border.setAbsoluteMaxSize(live.getAbsoluteMaxSize());
            border.setCenter(centerX = live.getCenterX(), centerZ = live.getCenterZ());
            border.setSize(size = live.getSize());
        }
        return border;
    }

    Region region(ServerLevel world, BlockPos center, int radius, int now) {
        int west = SectionPos.blockToSectionCoord(center.getX() - radius), north = SectionPos.blockToSectionCoord(center.getZ() - radius);
        int width = SectionPos.blockToSectionCoord(center.getX() + radius) - west + 1, depth = SectionPos.blockToSectionCoord(center.getZ() + radius) - north + 1;
        // Mobs standing near each other search the same ground, so one turn needs only a few of these.
        if (drawn != now) {
            regions.clear();
            drawn = now;
        }
        var bounds = new Bounds(world, west, north, width, depth);
        var known = regions.get(bounds);
        if (known != null && known.fresh(world)) return known;
        var patches = new Patch[width * depth];
        var chunks = world.getChunkSource();
        for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) {
            var chunk = chunks.getChunkNow(west + x, north + z);
            if (chunk != null) patches[x * depth + z] = patch(chunk, now);
        }
        var region = new Region(world, center, border(world), patches, west, north, width, depth);
        region.written = edits;
        regions.put(bounds, region);
        return region;
    }

    private record Bounds(ServerLevel world, int west, int north, int width, int depth) {}
    private final java.util.HashMap<Bounds, Region> regions = new java.util.HashMap<>();
    private int drawn = -1;
    // Block edits anywhere, counted on the server thread. A region drawn before one of them is drawn again.
    private static int edits;
    public static void edited() { edits++; }

    /** Blocks from a set of copied chunks. Anything outside them is unknown. */
    static final class Ground implements BlockGetter {
        private final Long2ObjectOpenHashMap<Patch> patches;
        private final int floor, height, lowest;

        Ground(ServerLevel world, Long2ObjectOpenHashMap<Patch> patches) {
            this.patches = patches;
            floor = world.getMinBuildHeight();
            height = world.getHeight();
            lowest = SectionPos.blockToSectionCoord(floor);
        }

        boolean known(int x, int z) { return patches.containsKey(ChunkPos.asLong(x >> 4, z >> 4)); }

        BlockState at(int x, int y, int z) {
            var patch = patches.get(ChunkPos.asLong(x >> 4, z >> 4));
            return patch == null || y < floor || y >= floor + height ? Blocks.AIR.defaultBlockState() : patch.at((y >> 4) - lowest, x, y, z);
        }

        /** One above the highest block in this column that is not air. */
        int surface(int x, int z) {
            var patch = patches.get(ChunkPos.asLong(x >> 4, z >> 4));
            for (int section = patch.sections.length - 1; section >= 0; section--) {
                if (patch.sections[section].states == null) continue;
                for (int y = 15; y >= 0; y--) if (!patch.at(section, x, y, z).isAir()) return (section + lowest << 4) + y + 1;
            }
            return floor;
        }

        @Override public BlockState getBlockState(BlockPos pos) { return at(pos.getX(), pos.getY(), pos.getZ()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getMinBuildHeight() { return floor; }
        @Override public int getHeight() { return height; }
    }

    /** The game's own search region, answering from copies. It reads no live chunk and has no block entities. */
    static final class Region extends PathNavigationRegion {
        private final Patch[] patches;
        private final WorldBorder border;
        private final int west, north, width, depth, floor, height, lowest;
        private int written;

        private Region(ServerLevel world, BlockPos center, WorldBorder border, Patch[] patches, int west, int north, int width, int depth) {
            super(world, center, center);
            this.patches = patches;
            this.border = border;
            this.west = west;
            this.north = north;
            this.width = width;
            this.depth = depth;
            floor = world.getMinBuildHeight();
            height = world.getHeight();
            lowest = SectionPos.blockToSectionCoord(floor);
            chunks[0][0] = null;
        }

        boolean fresh(ServerLevel world) {
            if (written == edits) return true;
            for (int east = 0; east < width; east++) for (int south = 0; south < depth; south++) {
                var chunk = world.getChunkSource().getChunkNow(west + east, north + south);
                var patch = patches[east * depth + south];
                if (chunk == null ? patch != null : patch == null || ((Source) chunk).auramchronos$edits() != patch.edits) return false;
            }
            written = edits;
            return true;
        }

        private Patch patch(int x, int z) {
            int east = (x >> 4) - west, south = (z >> 4) - north;
            return east < 0 || south < 0 || east >= width || south >= depth ? null : patches[east * depth + south];
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            if (isOutsideBuildHeight(pos)) return Blocks.AIR.defaultBlockState();
            var patch = patch(pos.getX(), pos.getZ());
            return patch == null ? Blocks.VOID_AIR.defaultBlockState()
                    : patch.at((pos.getY() >> 4) - lowest, pos.getX(), pos.getY(), pos.getZ());
        }

        /** Whether these blocks still look the way the search saw them. Runs on the server thread. */
        boolean current(ServerLevel world, BlockPos pos) {
            var chunk = world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            var patch = patch(pos.getX(), pos.getZ());
            if (chunk == null || patch == null) return chunk == null && patch == null;
            if (((Source) chunk).auramchronos$edits() == patch.edits) return true;
            for (var cell : List.of(pos.below(), pos, pos.above())) if (chunk.getBlockState(cell) != getBlockState(cell)) return false;
            return true;
        }

        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return this; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) { return List.of(); }
        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public int getMinBuildHeight() { return floor; }
        @Override public int getHeight() { return height; }
        @Override public ProfilerFiller getProfiler() { return InactiveProfiler.INSTANCE; }
    }
}
