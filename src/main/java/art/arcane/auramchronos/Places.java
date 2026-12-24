package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Looks for beds, job blocks and bells around a villager on workers. The server then checks which of them are still
 * free and applies the villager's own patience with places it failed to reach.
 */
public final class Places {
    private static final PredictionLane.Source NEAR = new PredictionLane.Source("places", PredictionLane.Purpose.PLAY),
            FAR = new PredictionLane.Source("places-far", PredictionLane.Purpose.LIVE);
    private static final int NEARBY = 64;

    /** The game's store of places. It forgets a column's copy whenever something in that column changes. */
    public interface Store {
        /** Null when another thread has been writing here. */
        Column auramchronos$column(int chunkX, int chunkZ, java.util.function.Supplier<Column> make);
    }

    /** Every place in one chunk, whatever its type and whether or not it is taken. */
    public static final class Column {
        private static final Column EMPTY = new Column(List.of());
        private final List<Pair<Holder<PoiType>, BlockPos>> places;
        private Column(List<Pair<Holder<PoiType>, BlockPos>> places) { this.places = places; }
    }

    /** One search, held by the mob for the behavior that asked. */
    public static final class Search {
        private List<Pair<Holder<PoiType>, BlockPos>> found;
        private boolean pending = true;
        public boolean pending() { return pending; }
    }

    private record Question(Column[] columns, Predicate<Holder<PoiType>> types, BlockPos center, int range) {}
    private record Found(List<Pair<Holder<PoiType>, BlockPos>> places) {}

    private Places() {}

    private static Found search(Question question) {
        var center = question.center;
        var found = new ArrayList<Pair<Holder<PoiType>, BlockPos>>();
        for (var column : question.columns) for (var place : column.places) {
            var pos = place.getSecond();
            if (Math.abs(pos.getX() - center.getX()) <= question.range && Math.abs(pos.getZ() - center.getZ()) <= question.range
                    && pos.distSqr(center) <= question.range * question.range && question.types.test(place.getFirst())) found.add(place);
        }
        found.sort(Comparator.comparingDouble(place -> place.getSecond().distSqr(center)));
        return new Found(found);
    }

    /** Answers a villager's search, nearest first, or null to let the game search now. An empty answer may mean a worker is looking. */
    public static Stream<Pair<Holder<PoiType>, BlockPos>> find(ServerLevel world, PoiManager manager, PathfinderMob mob, Object behavior,
                                                              Predicate<Holder<PoiType>> types, Predicate<BlockPos> allowed, BlockPos center, int range) {
        var runtime = world.getServer().isSameThread() ? Chronos.owner(world.getServer()) : null;
        if (runtime == null || runtime.workers() == 0 || !MachineEngine.allows(world.getServer(), "sight")) return null;
        var searches = ((Routes.Navigator) mob.getNavigation()).auramchronos$desk().searches;
        var landed = searches.remove(behavior);
        // Who else took a place, or gave one up, is only known here.
        if (landed != null && landed.found != null)
            return landed.found.stream().filter(place -> manager.getFreeTickets(place.getSecond()) > 0 && allowed.test(place.getSecond()));
        var search = new Search();
        int now = world.getServer().getTickCount();
        double distance = Chronos.distance(world, center);
        searches.put(behavior, search);
        runtime.lane().request(new PredictionLane.Priority(Chronos.area(world, center), now, 0, distance, distance <= NEARBY ? NEAR : FAR), now, Places::search,
                () -> new Question(columns(world, manager, center, range), types, center, range), answer -> {
            search.pending = false;
            if (answer.failure() == null) search.found = answer.value().places;
            else searches.remove(behavior, search);
        });
        return Stream.empty();
    }

    private static Column[] columns(ServerLevel world, PoiManager manager, BlockPos center, int range) {
        int reach = Math.floorDiv(range, 16) + 1, west = (center.getX() >> 4) - reach, north = (center.getZ() >> 4) - reach, width = reach * 2 + 1;
        var columns = new Column[width * width];
        for (int x = 0; x < width; x++) for (int z = 0; z < width; z++) {
            int chunkX = west + x, chunkZ = north + z;
            columns[x * width + z] = ((Store) manager).auramchronos$column(chunkX, chunkZ, () -> {
                var places = new ArrayList<Pair<Holder<PoiType>, BlockPos>>();
                manager.getInChunk(type -> true, new net.minecraft.world.level.ChunkPos(chunkX, chunkZ), PoiManager.Occupancy.ANY)
                        .forEach(record -> places.add(Pair.of(record.getPoiType(), record.getPos())));
                return places.isEmpty() ? Column.EMPTY : new Column(List.copyOf(places));
            });
        }
        return columns;
    }

    public static long column(long section) { return net.minecraft.world.level.ChunkPos.asLong(SectionPos.x(section), SectionPos.z(section)); }
}
