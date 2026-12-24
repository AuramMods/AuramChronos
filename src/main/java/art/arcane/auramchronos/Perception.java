package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.PredictionLane.Purpose;
import art.arcane.auramchronos.api.PredictionLane.Source;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Finds and ranks the entities around a mob on workers. Everyone asking in one turn shares one copy of where things
 * stand. Line of sight and a mob's own rules need the live world, so the server applies them, nearest first.
 */
public final class Perception {
    private static final Source NEAR = new Source("sight", Purpose.PLAY), FAR = new Source("sight-far", Purpose.LIVE);
    private static final int NEARBY = 64, FRESH = 20, RENEWED = 5, REMEMBERED = 200, REMINDER = 10;

    /** One place in the code that looks for entities, and what it last asked. */
    public static final class Watcher {
        private boolean pending;
        // The crowd the worker looked at, and whom it found there, nearest first.
        private Entity[] crowd;
        private int[] found;
        private int landed, wasted;
        public boolean pending() { return pending; }
        public boolean ready(int now) { return found != null && now - landed <= FRESH; }
        private void clear() {
            found = null;
            crowd = null;
        }

        /** Uses up an answer that is in. Returns the nearest one that passes, or null. */
        public <T extends Entity> T nearest(ServerLevel world, Entity observer, Class<T> type, java.util.function.Predicate<T> test) {
            var order = found;
            var entities = crowd;
            clear();
            for (int index : order) {
                var entity = entities[index];
                if (entity == observer || entity.level() != world || entity.isRemoved()) continue;
                var candidate = type.cast(entity);
                if (test.test(candidate)) return candidate;
            }
            return null;
        }
    }

    // Entities are carried along as names for the server. Workers only read the numbers and classes beside them.
    private static final class Crowd {
        final Entity[] entities;
        final Class<?>[] types;
        final double[] x, y, z;
        final float[] half, height;
        final int size;

        Crowd(ServerLevel world) {
            var living = new ArrayList<Entity>();
            for (var entity : world.getEntities().getAll())
                if (entity instanceof LivingEntity || entity instanceof net.minecraft.world.entity.item.ItemEntity) living.add(entity);
            size = living.size();
            entities = living.toArray(Entity[]::new);
            types = new Class<?>[size];
            x = new double[size];
            y = new double[size];
            z = new double[size];
            half = new float[size];
            height = new float[size];
            for (int index = 0; index < size; index++) {
                var entity = entities[index];
                types[index] = entity.getClass();
                x[index] = entity.getX();
                y[index] = entity.getY();
                z[index] = entity.getZ();
                half[index] = entity.getBbWidth() / 2;
                height[index] = entity.getBbHeight();
            }
        }

        private boolean before(int left, int right, Question question) {
            int nearer = Double.compare(question.distance(left), question.distance(right));
            if (nearer != 0) return nearer < 0;
            int columns = Integer.compare(SectionPos.blockToSectionCoord(x[left]), SectionPos.blockToSectionCoord(x[right]));
            if (columns != 0) return columns < 0;
            int sections = Long.compare(section(left), section(right));
            return sections != 0 ? sections < 0 : left < right;
        }

        private long section(int index) {
            return SectionPos.asLong(SectionPos.blockToSectionCoord(x[index]), SectionPos.blockToSectionCoord(y[index]), SectionPos.blockToSectionCoord(z[index]));
        }
    }

    private record Question(Crowd crowd, Class<?> type, AABB area, double x, double y, double z) {
        double distance(int index) {
            double east = crowd.x[index] - x, up = crowd.y[index] - y, south = crowd.z[index] - z;
            return east * east + up * up + south * south;
        }
    }

    private static int[] rank(Question question) {
        var crowd = question.crowd;
        var area = question.area;
        long[] found = new long[16];
        int count = 0;
        for (int index = 0; index < crowd.size; index++) {
            double x = crowd.x[index], y = crowd.y[index], z = crowd.z[index];
            float half = crowd.half[index];
            if (x + half <= area.minX || x - half >= area.maxX || z + half <= area.minZ || z - half >= area.maxZ
                    || y + crowd.height[index] <= area.minY || y >= area.maxY || !question.type.isAssignableFrom(crowd.types[index])) continue;
            double east = x - question.x, up = y - question.y, south = z - question.z;
            if (count == found.length) found = Arrays.copyOf(found, count * 2);
            found[count++] = (long) Float.floatToRawIntBits((float) (east * east + up * up + south * south)) << 32 | index;
        }
        Arrays.sort(found, 0, count);
        int[] order = new int[count];
        for (int index = 0; index < count; index++) order[index] = (int) found[index];
        // The keys hold rounded distances. Within a tie the exact ones decide, and then the order the game reads sections in.
        for (int from = 0; from < count; ) {
            int to = from + 1;
            while (to < count && found[to] >>> 32 == found[from] >>> 32) to++;
            for (int index = from + 1; index < to; index++) for (int place = index; place > from && crowd.before(order[place], order[place - 1], question); place--) {
                int moved = order[place];
                order[place] = order[place - 1];
                order[place - 1] = moved;
            }
            from = to;
        }
        return order;
    }

    private final Chronos runtime;
    private final Map<ServerLevel, Crowd> crowds = new IdentityHashMap<>();
    private int taken = -1;

    Perception(Chronos runtime) { this.runtime = runtime; }

    private Crowd crowd(ServerLevel world, int now) {
        if (taken != now) {
            crowds.clear();
            taken = now;
        }
        return crowds.computeIfAbsent(world, Crowd::new);
    }

    static Perception of(ServerLevel world) {
        var runtime = world.getServer().isSameThread() ? Chronos.owner(world.getServer()) : null;
        return runtime == null || runtime.workers() == 0 || !MachineEngine.allows(world.getServer(), "sight") || Compat.planet(world) ? null : runtime.perception();
    }

    /**
     * Answers an entity query for one watcher. Returns null to query the world now, an empty list while a worker is
     * looking, and otherwise what it found, nearest first. The landed callback runs when the answer arrives.
     */
    public static <T extends Entity> List<T> look(ServerLevel world, Watcher watcher, LivingEntity observer, Class<T> type, AABB area,
                                                  double x, double y, double z, Consumer<ServerLevel> landed) {
        var perception = of(world);
        if (perception == null) return null;
        int now = world.getServer().getTickCount();
        if (watcher.ready(now)) {
            var result = new ArrayList<T>(watcher.found.length);
            for (int index : watcher.found) {
                var entity = watcher.crowd[index];
                if (entity != observer && entity.level() == world && !entity.isRemoved()) result.add(type.cast(entity));
            }
            watcher.clear();
            return result;
        }
        if (!watcher.pending) {
            watcher.clear();
            perception.ask(world, watcher, observer, type, area, x, y, z, landed, now);
        }
        return new ArrayList<>();
    }

    /** Every place one piece of mob code looks for entities, in the order it looks. */
    public static final class Scout {
        private final boolean patient;
        private final List<Watcher> watchers = new ArrayList<>(1);
        private Mob mob;
        private int next;

        /** A patient scout sees nobody until its first answer. Any other looks for itself that once. */
        public Scout(boolean patient) { this.patient = patient; }
    }

    /** A goal that only wants to know whether anyone is there. It asks again soon, so nobody yet is a fair answer. */
    public interface Seeker {
        Scout auramchronos$scout();
        Mob auramchronos$seeker();
    }

    private static Scout scout;

    /** Runs code that looks around for a mob. The entity lists it reads on the way come from workers. */
    public static void seek(Scout looking, Mob mob, Runnable original) {
        if (!(mob.level() instanceof ServerLevel world) || of(world) == null) {
            original.run();
            return;
        }
        var outer = scout;
        scout = looking;
        looking.mob = mob;
        looking.next = 0;
        try {
            original.run();
        } finally {
            scout = outer;
        }
    }

    /**
     * Answers a list of entities for the goal being checked, or null to read the world now. A goal keeps its last list
     * while a new one is on the way. Whoever left or moved out since is dropped from it.
     */
    public static <T extends Entity> List<T> survey(ServerLevel world, Class<?> base, java.util.function.Function<Entity, T> cast, AABB area, java.util.function.Predicate<? super T> filter) {
        var looking = scout;
        if (looking == null || !LivingEntity.class.isAssignableFrom(base) || looking.mob.level() != world) return null;
        var perception = of(world);
        if (perception == null) return null;
        int now = world.getServer().getTickCount(), index = looking.next++;
        if (index == looking.watchers.size()) looking.watchers.add(new Watcher());
        var watcher = looking.watchers.get(index);
        // Some goals look so rarely that every list is out of date by the next time. Those look for themselves.
        if (watcher.wasted >= 2) return null;
        if (watcher.found != null && now - watcher.landed > REMEMBERED) {
            watcher.wasted++;
            watcher.clear();
        }
        var mob = looking.mob;
        boolean alone = !looking.patient && watcher.found == null;
        var result = new ArrayList<T>();
        if (watcher.found != null) for (int place : watcher.found) {
            var entity = watcher.crowd[place];
            if (entity == mob || entity.level() != world || entity.isRemoved()) continue;
            double half = entity.getBbWidth() / 2;
            if (entity.getX() + half <= area.minX || entity.getX() - half >= area.maxX || entity.getZ() + half <= area.minZ || entity.getZ() - half >= area.maxZ
                    || entity.getY() + entity.getBbHeight() <= area.minY || entity.getY() >= area.maxY) continue;
            var candidate = cast.apply(entity);
            if (candidate != null && filter.test(candidate)) result.add(candidate);
        }
        if (watcher.found != null && !watcher.pending) watcher.wasted = 0;
        if (!watcher.pending && (watcher.found == null || now - watcher.landed >= RENEWED)) {
            perception.ask(world, watcher, mob, base, area, mob.getX(), mob.getEyeY(), mob.getZ(), null, now);
        }
        return alone ? null : result;
    }

    /** Whether a mob may skip telling other mods again about the target it already has. They hear of it twice a second. */
    public static boolean told(ServerLevel world, int last) {
        int now = world.getServer().getTickCount();
        return last != 0 && now >= last && now - last < REMINDER && of(world) != null;
    }

    private void ask(ServerLevel world, Watcher watcher, LivingEntity observer, Class<?> type, AABB area, double x, double y, double z,
                     Consumer<ServerLevel> landed, int now) {
        watcher.pending = true;
        double distance = Chronos.distance(world, observer.blockPosition());
        var zone = Chronos.area(world, observer.blockPosition());
        var seen = new Crowd[1];
        runtime.lane().request(new PredictionLane.Priority(zone, now, 0, distance, distance <= NEARBY ? NEAR : FAR), now, Perception::rank, () -> {
            seen[0] = crowd(world, world.getServer().getTickCount());
            return new Question(seen[0], type, area, x, y, z);
        }, answer -> {
            watcher.pending = false;
            if (answer.failure() != null || observer.isRemoved() || observer.level() != world) return;
            watcher.found = answer.value();
            watcher.crowd = seen[0].entities;
            watcher.landed = world.getServer().getTickCount();
            if (landed != null) landed.accept(world);
        });
    }
}
