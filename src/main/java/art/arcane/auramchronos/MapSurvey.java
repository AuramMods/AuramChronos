package art.arcane.auramchronos;

import art.arcane.auramchronos.mixin.minecraft.BiomeManagerAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import static art.arcane.auramchronos.Chronos.Site.SURVEY;
import static art.arcane.auramchronos.SurfaceCorners.*;
import static art.arcane.auramchronos.api.PredictionLane.*;

public final class MapSurvey implements Lifetime, AutoCloseable {
    private static final Source LIVE = new Source("SURVEY", Purpose.LIVE);
    private static final Source SHADOW = new Source("SURVEY", Purpose.SHADOW);

    public interface Scope {
        MapSurvey auramchronos$exchange(MapSurvey next);
    }

    private final Thread owner = Thread.currentThread();
    private final long lifetime = BIRTHS.incrementAndGet();
    private final Chronos runtime;
    private final ServerLevel world;
    private final int minX, minZ, tick;
    private final SurfacePlan plan;
    private final Scope scope;
    private final MapSurvey previous;
    private final BiomeManager reference;
    private final BlockPos.MutableBlockPos expected = new BlockPos.MutableBlockPos();
    private int hits, reads;

    @Override public long auramchronos$chronosLifetime() { return lifetime; }

    public static MapSurvey open(Level level, Entity entity, MapItemSavedData data) {
        var runtime = Chronos.current(level, SURVEY);
        if (runtime == null || level.getClass() != ServerLevel.class || entity.getClass() != ServerPlayer.class
                || entity.level() != level || data.getClass() != MapItemSavedData.class || data.scale != 0
                || data.dimension != level.dimension() || level.getBiomeManager().getClass() != BiomeManager.class) return null;
        return new MapSurvey(runtime, (ServerLevel) level, data);
    }

    private MapSurvey(Chronos runtime, ServerLevel world, MapItemSavedData data) {
        this.runtime = runtime;
        this.world = world;
        tick = world.getServer().getTickCount();
        minX = data.centerX - SIZE / 2;
        minZ = data.centerZ - SIZE / 2;
        var manager = world.getBiomeManager();
        long seed = ((BiomeManagerAccess) manager).auramchronos$biomeZoomSeed();
        plan = new SurfacePlan(runtime.survey(), seed, minX, minZ);
        reference = runtime.mode(SURVEY) == Chronos.Mode.SHADOW ? new BiomeManager((quartX, quartY, quartZ) -> {
            expected.set(quartX, quartY, quartZ);
            return null;
        }, seed) : null;
        scope = (Scope) manager;
        previous = scope.auramchronos$exchange(this);
    }

    public int corner(BlockPos pos) {
        if (owner != Thread.currentThread() || Chronos.current(world, SURVEY) != runtime
                || world.getServer().getTickCount() != tick) return -1;
        reads++;
        if (runtime.mode(SURVEY) == Chronos.Mode.OBSERVE) return -1;
        int column = pos.getX() - minX;
        int row = pos.getZ() - minZ;
        if (!plan.eligible(column, pos.getY(), row)) return -1;
        int index = column / WIDTH;
        var result = plan.ready(index);
        if (result == null) {
            long start = System.nanoTime();
            var area = new Area(world.dimension().location().toString(), (minX + SIZE / 2) >> 4, (minZ + SIZE / 2) >> 4);
            var selected = plan.select(index, new Priority(area, tick, 0, 0, reference == null ? LIVE : SHADOW));
            result = selected.corners();
            runtime.record(world, pos, this, SURVEY, start, System.nanoTime(), WIDTH * SIZE,
                    "surface-strip", Integer.toString(index), selected.reason(), selected.timing());
        }
        int winner = result.at(column % WIDTH, row);
        hits++;
        if (reference == null) return winner;
        reference.getBiome(pos);
        if (expected.getX() != ((pos.getX() - 2) >> 2) + (winner >> 2)
                || expected.getY() != ((pos.getY() - 2) >> 2) + ((winner >> 1) & 1)
                || expected.getZ() != ((pos.getZ() - 2) >> 2) + (winner & 1)) {
            runtime.record(world, pos, this, SURVEY, 0, 0, 1, "surface-strip", null, "mismatch");
            runtime.disable(SURVEY);
        }
        return -1;
    }

    @Override public void close() {
        scope.auramchronos$exchange(previous);
        plan.close();
        if (Chronos.current(world, SURVEY) == runtime) runtime.record(world,
                new BlockPos(minX + SIZE / 2, 0, minZ + SIZE / 2), this, SURVEY, 0, 0, hits,
                runtime.recording() ? Integer.toString(reads) : null, null,
                hits == 0 ? "native" : reference == null ? "reused" : "matched");
    }
}
