package art.arcane.auramchronos;

import art.arcane.auramchronos.api.GroundHazards;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.mixin.minecraft.ChronosChunkAccess;
import art.arcane.auramchronos.mixin.minecraft.ChronosRegionAccess;
import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraftforge.common.extensions.IForgeBlock;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import static art.arcane.auramchronos.api.GroundHazards.*;
import static art.arcane.auramchronos.api.Operations.*;

final class GroundBinding implements Binding<GroundBinding.View, Patch, Table> {
    private static final Traits REQUIRED = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("three-layer hazard halo", Direction.READ, Scope.NEIGHBOR)), Set.of("walk evaluator"),
            Set.of(Effect.MOVE_CURSOR), Set.of(Wake.INPUT, Wake.REMOVE, Wake.RELOAD, Wake.DEADLINE),
            Set.of(Stop.CALLBACK, Stop.UNKNOWN, Stop.CONFLICT));
    private static final Family<Patch, Table> FAMILY = new Family<>("ordered-ground-hazards", Patch.class,
            Table.class, REQUIRED, new GroundHazards());
    private final boolean sable = ModList.get().isLoaded("sable");
    private final MethodHandle provider;
    private final String unsupported;
    private final boolean stone, smooth, magma;

    private GroundBinding() {
        MethodHandle lookup = null;
        String reason = null;
        boolean plainStone = false, plainSmooth = false, plainMagma = false;
        try {
            if (!plain(Blocks.AIR, AirBlock.class)) reason = "air-override";
            else {
                plainStone = plain(Blocks.STONE, Block.class);
                plainSmooth = plain(Blocks.SMOOTH_STONE, Block.class);
                plainMagma = plain(Blocks.MAGMA_BLOCK, MagmaBlock.class);
                try {
                    Class<?> registry = Class.forName("net.fabricmc.fabric.api.registry.LandPathNodeTypesRegistry");
                    lookup = MethodHandles.lookup().unreflect(registry.getMethod("getPathNodeTypeProvider", Block.class));
                } catch (ClassNotFoundException missing) {
                    if (ModList.get().isLoaded("connector") || ModList.get().isLoaded("fabric_content_registries_v0"))
                        reason = "missing-registry";
                }
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
            reason = "registry-" + failure.getClass().getSimpleName();
        }
        provider = lookup;
        unsupported = reason;
        stone = plainStone;
        smooth = plainSmooth;
        magma = plainMagma;
    }

    private static boolean plain(Block block, Class<?> type) throws NoSuchMethodException {
        return block.getClass() == type && type.getMethod("getAdjacentBlockPathType", BlockState.class,
                BlockGetter.class, BlockPos.class, Mob.class, BlockPathTypes.class).getDeclaringClass() == IForgeBlock.class
                && block.defaultBlockState().getFluidState() == Fluids.EMPTY.defaultFluidState();
    }

    private String policy(View view) {
        if (unsupported != null) return unsupported;
        if (Fluids.EMPTY.defaultFluidState().is(FluidTags.WATER)
                || WalkNodeEvaluator.isBurningBlock(Blocks.AIR.defaultBlockState())) return "tags";
        try {
            if (provider != null && provider.invoke(Blocks.AIR) != null) return "air-provider";
            view.stone = stone && !WalkNodeEvaluator.isBurningBlock(Blocks.STONE.defaultBlockState())
                    && (provider == null || provider.invoke(Blocks.STONE) == null);
            view.smooth = smooth && !WalkNodeEvaluator.isBurningBlock(Blocks.SMOOTH_STONE.defaultBlockState())
                    && (provider == null || provider.invoke(Blocks.SMOOTH_STONE) == null);
            view.magma = magma && WalkNodeEvaluator.isBurningBlock(Blocks.MAGMA_BLOCK.defaultBlockState())
                    && (provider == null || provider.invoke(Blocks.MAGMA_BLOCK) == null);
            return view.stone || view.smooth ? null : "no-solid";
        } catch (Throwable failure) {
            if (failure instanceof VirtualMachineError fatal) throw fatal;
            return "provider-error";
        }
    }

    private static final class Plots {
        static boolean fixed(Mob mob, int chunkX, int chunkZ) {
            var plots = SubLevelContainer.getContainer(mob.level());
            return plots != null && plots.getClass() == ServerSubLevelContainer.class && plots.getLoadedCount() == 0
                    && Sable.HELPER != null && Sable.HELPER.getClass() == ActiveSableCompanion.class
                    && Sable.HELPER.getTrackingOrVehicleSubLevel(mob) == null
                    && !Sable.HELPER.isInPlotGrid(mob.level(), chunkX, chunkZ);
        }
    }

    static Bound<View, Patch, Table> register(Operations catalog) {
        var extra = new Traits(Clock.ELIGIBLE_CALL, Set.of(), Set.of("ground navigation"), Set.of(),
                Set.of(Wake.MOVE, Wake.RELINK), Set.of());
        return catalog.register(1, new Key(Kind.ENTITY, "minecraft:villager", "walk-neighbor-hazards"), FAMILY,
                extra, new GroundBinding(), traits -> traits.effects().equals(Set.of(Effect.MOVE_CURSOR)));
    }

    record Source(long chunk, long lower, long upper) {}

    static final class View implements IntUnaryOperator {
        final Mob mob;
        final PathNavigationRegion region;
        final BlockPos.MutableBlockPos cursor;
        final int east, height, south, center, originX, originZ;
        private LevelChunkSection[] halo;
        private LevelChunk chunk;
        private LevelChunkSection lower, upper;
        private boolean stone, smooth, magma;

        View(Mob mob, PathNavigationRegion region, BlockPos.MutableBlockPos cursor) {
            this.mob = mob;
            this.region = region;
            this.cursor = cursor;
            east = cursor.getX();
            height = cursor.getY();
            south = cursor.getZ();
            int local = (south & 15) * 16 + (east & 15);
            center = interior(local) ? local : 17;
            originX = east - (center & 15);
            originZ = south - (center >> 4);
        }

        Source source() {
            return new Source(((Lifetime) chunk).auramchronos$chronosLifetime(), ((Lifetime) lower).auramchronos$chronosLifetime(),
                    ((Lifetime) upper).auramchronos$chronosLifetime());
        }

        @Override public int applyAsInt(int address) {
            int vertical = height - 1 + (address >> 8);
            boolean bottom = (vertical >> 4) == ((height - 1) >> 4);
            if (halo != null) {
                int blockX = originX + (address & 15), blockZ = originZ + (address >> 4 & 15);
                int index = ((blockX >> 4) - (originX >> 4)) + 2 * ((blockZ >> 4) - (originZ >> 4));
                return read(halo[bottom ? index : index + 4], blockX, vertical, blockZ);
            }
            return read(bottom ? lower : upper, address, vertical, address >> 4);
        }

        private int read(LevelChunkSection section, int blockX, int vertical, int blockZ) {
            if (section.hasOnlyAir()) return AIR;
            var state = section.getBlockState(blockX & 15, vertical & 15, blockZ & 15);
            if (state == Blocks.AIR.defaultBlockState()) return AIR;
            if (smooth && state == Blocks.SMOOTH_STONE.defaultBlockState()) return SMOOTH_STONE;
            if (stone && state == Blocks.STONE.defaultBlockState()) return STONE;
            return magma && state == Blocks.MAGMA_BLOCK.defaultBlockState() ? MAGMA : UNKNOWN;
        }

        BlockPathTypes result(int decision) {
            return decision == CLEAR ? BlockPathTypes.WALKABLE : BlockPathTypes.DANGER_FIRE;
        }

        boolean matches(int decision, BlockPathTypes actual) {
            int last = decision == CLEAR ? center + 529 : decision;
            return actual == result(decision) && cursor.getX() == originX + (last & 15)
                    && cursor.getY() == height - 1 + (last >> 8) && cursor.getZ() == originZ + (last >> 4 & 15);
        }

        void move(int decision) {
            int last = decision == CLEAR ? center + 529 : decision;
            cursor.set(originX + (last & 15), height - 1 + (last >> 8), originZ + (last >> 4 & 15));
        }
    }

    @Override public Class<View> type() { return View.class; }

    @Override public String reject(View view) {
        var mob = view.mob;
        if (mob.getClass() != Villager.class || mob.isRemoved() || mob.isNoAi()
                || mob.getNavigation().getClass() != GroundPathNavigation.class) return "mob";
        if (!(mob.level() instanceof ServerLevel world) || world.dimension() != Level.OVERWORLD || world.isDebug()
                || view.region.getClass() != PathNavigationRegion.class) return "world";
        var generator = world.getChunkSource().getGenerator().getClass();
        if (generator != FlatLevelSource.class && generator != NoiseBasedChunkGenerator.class) return "frame";
        if (view.height <= world.getMinBuildHeight() || view.height >= world.getMaxBuildHeight() - 1) return "height";
        int west = (view.east - 1) >> 4, east = (view.east + 1) >> 4;
        int north = (view.south - 1) >> 4, south = (view.south + 1) >> 4;
        if (west != east || north != south) view.halo = new LevelChunkSection[8];
        for (int chunkZ = north; chunkZ <= south; chunkZ++) {
            for (int chunkX = west; chunkX <= east; chunkX++) {
                String reason = resolve(view, world, chunkX, chunkZ);
                if (reason != null) return reason;
                if (view.halo != null) {
                    int index = chunkX - west + 2 * (chunkZ - north);
                    view.halo[index] = view.lower;
                    view.halo[index + 4] = view.upper;
                }
            }
        }
        return policy(view);
    }

    private String resolve(View view, ServerLevel world, int chunkX, int chunkZ) {
        if (sable && !Plots.fixed(view.mob, chunkX, chunkZ)) return "frame";
        var region = (ChronosRegionAccess) view.region;
        int column = chunkX - region.auramchronos$centerX(), row = chunkZ - region.auramchronos$centerZ();
        var chunks = region.auramchronos$chunks();
        if (region.auramchronos$world() != world || column < 0 || column >= chunks.length || row < 0 || row >= chunks[column].length
                || !(chunks[column][row] instanceof LevelChunk chunk) || chunk.getClass() != LevelChunk.class
                || chunk.getLevel() != world || !((ChronosChunkAccess) chunk).auramchronos$loaded()
                || chunk.getPos().x != chunkX || chunk.getPos().z != chunkZ) return "unloaded";
        view.chunk = chunk;
        view.lower = chunk.getSection(chunk.getSectionIndex(view.height - 1));
        view.upper = chunk.getSection(chunk.getSectionIndex(view.height + 1));
        if (view.lower.getClass() != LevelChunkSection.class || view.upper.getClass() != LevelChunkSection.class) return "section";
        return null;
    }

    @Override public Patch capture(View view) {
        if (view.halo != null) throw new IllegalArgumentException("Cross-chunk scans are demand-only");
        return new Patch(view);
    }
    @Override public boolean valid(View view, Patch snapshot, Table table) { return table.current(snapshot, view.center, view); }
    @Override public void apply(View view, Table table) { view.move(table.answer(view.center)); }
}
