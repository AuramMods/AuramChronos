package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Looks for places where something could spawn, on workers. Nearly every place the game tries is inside stone or in
 * mid air. The server gets only the rest, and there the game's own code picks the mob, rolls its chances and checks
 * every rule against the live world.
 */
public final class Spawning {
    static final String FAMILY = "spawn-places";
    private static final PredictionLane.Source SOURCE = new PredictionLane.Source(FAMILY, PredictionLane.Purpose.LIVE);
    // The game tries three small groups per start, and a group wanders a step at a time.
    private static final int GROUPS = 3, STEPS = 16, REACH = 6;
    /** Turns that may be out at once, and chunks copied for the first time in one turn. */
    private static final int WAITING = 4, NEW_CHUNKS = 8;
    private static final int GROUND = 1, WATER = 2, LAVA = 4, ANYWHERE = 8;

    /** The game's count of what already lives here, and its own way to spawn at a place it approves of. */
    public interface Census {
        boolean auramchronos$room(MobCategory category, LevelChunk chunk);
        void auramchronos$spawn(MobCategory category, ServerLevel world, LevelChunk chunk, BlockPos pos);
    }

    private static final MobCategory[] CATEGORIES = MobCategory.values();
    // The game scales its limits to the 17 by 17 chunks around one player.
    private static final int AREA = 17 * 17;

    private record Question(Terrain.Ground ground, long[] chunks, int categories, int[] habits, double[] players, long seed) {}
    /** A start worth handing to the game: where, which groups have somewhere to stand, and how each group wanders. */
    private record Start(MobCategory category, BlockPos pos, int groups, byte[] steps) {}
    private record Starts(Map<Long, List<Start>> places) {}

    private static final class Field {
        final int[] habits = new int[CATEGORIES.length];
        final ArrayDeque<Starts> answers = new ArrayDeque<>();
        Long2ObjectOpenHashMap<Terrain.Patch> patches = new Long2ObjectOpenHashMap<>();
        Starts current;
        // The game offers the same few lists over and over.
        final java.util.Set<Object> heard = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        int turn = -1, out, fresh, categories;
    }

    private final Chronos runtime;
    private final Map<ServerLevel, Field> fields = new IdentityHashMap<>();
    private Start running;
    private int group, step;
    private int failures;

    Spawning(Chronos runtime) { this.runtime = runtime; }

    private static Spawning of(ServerLevel world) {
        if (!MachineEngine.INSTALLED || !world.getServer().isSameThread()) return null;
        var runtime = Chronos.owner(world.getServer());
        return runtime == null || runtime.workers() == 0 || !MachineEngine.allows(world.getServer(), FAMILY) || runtime.spawning().failures >= 3 ? null : runtime.spawning();
    }

    private static int habit(EntityType<?> type) {
        var placement = SpawnPlacements.getPlacementType(type);
        return placement == SpawnPlacements.Type.ON_GROUND ? GROUND : placement == SpawnPlacements.Type.IN_WATER ? WATER
                : placement == SpawnPlacements.Type.IN_LAVA ? LAVA : ANYWHERE;
    }

    // Where each kind of mob in this dimension can stand, from every biome and structure it has.
    private static void learn(ServerLevel world, int[] habits) {
        for (var biome : world.getChunkSource().getGenerator().getBiomeSource().possibleBiomes())
            for (var category : CATEGORIES) learn(habits, category, biome.value().getMobSettings().getMobs(category).unwrap());
        for (var structure : world.registryAccess().registryOrThrow(Registries.STRUCTURE))
            structure.spawnOverrides().forEach((category, override) -> learn(habits, category, override.spawns().unwrap()));
    }

    private static void learn(int[] habits, MobCategory category, List<MobSpawnSettings.SpawnerData> mobs) {
        for (var mob : mobs) habits[category.ordinal()] |= habit(mob.type);
    }

    /** Notes mobs another mod adds as the game asks what may spawn. */
    public static void offered(ServerLevel world, MobCategory category, List<MobSpawnSettings.SpawnerData> mobs) {
        var spawning = of(world);
        var field = spawning == null ? null : spawning.fields.get(world);
        if (field == null || field.heard.size() < 1024 && !field.heard.add(mobs)) return;
        learn(field.habits, category, mobs);
    }

    /** One chunk's turn to spawn something. Returns whether workers have taken over choosing where. */
    public static boolean visit(ServerLevel world, LevelChunk chunk, NaturalSpawner.SpawnState living, boolean friendly, boolean hostile, boolean lasting) {
        var spawning = of(world);
        if (spawning == null) return false;
        var field = spawning.fields.computeIfAbsent(world, ignored -> {
            var made = new Field();
            learn(world, made.habits);
            return made;
        });
        int now = world.getServer().getTickCount();
        if (field.turn != now) {
            field.turn = now;
            field.fresh = 0;
            field.current = field.answers.poll();
            field.categories = field.out >= WAITING ? 0 : open(living, field.habits, friendly, hostile, lasting);
        }
        var census = (Census) living;
        long key = chunk.getPos().toLong();
        var starts = field.current == null ? null : field.current.places.get(key);
        // Animals get a turn only now and then. Their places arrive a turn later and are still used.
        if (starts != null) for (var start : starts)
            if ((start.category.isFriendly() ? friendly : hostile) && census.auramchronos$room(start.category, chunk)) spawning.run(start, world, chunk, census);
        // Copying a chunk for the first time costs the most, so it is spread over a few turns.
        if (field.categories != 0 && (((Terrain.Source) chunk).auramchronos$patch() != null || ++field.fresh <= NEW_CHUNKS))
            field.patches.put(key, spawning.runtime.routes().terrain().patch(chunk, now));
        return true;
    }

    // Which categories have any room left in this dimension and somewhere to stand at all.
    private static int open(NaturalSpawner.SpawnState living, int[] habits, boolean friendly, boolean hostile, boolean lasting) {
        int open = 0;
        for (var category : CATEGORIES)
            if (category != MobCategory.MISC && habits[category.ordinal()] != 0 && (category.isFriendly() ? friendly : hostile) && (lasting || !category.isPersistent())
                    && living.getMobCategoryCounts().getInt(category) < category.getMaxInstancesPerChunk() * living.getSpawnableChunkCount() / AREA)
                open |= 1 << category.ordinal();
        return open;
    }

    private void run(Start start, ServerLevel world, LevelChunk chunk, Census census) {
        long begun = System.nanoTime();
        running = start;
        group = -1;
        try {
            census.auramchronos$spawn(start.category, world, chunk, start.pos);
        } finally {
            running = null;
            runtime.lane().applied(SOURCE, System.nanoTime() - begun);
        }
    }

    /** The size of the group about to wander, before a mob is chosen. A group with nowhere to stand is skipped. */
    public static float group(ServerLevel world, java.util.function.DoubleSupplier original) {
        var spawning = active(world);
        if (spawning == null) return (float) original.getAsDouble();
        spawning.group++;
        spawning.step = 0;
        return (spawning.running.groups >> spawning.group & 1) == 0 ? 0 : (float) original.getAsDouble();
    }

    /** The next step of a wandering group, as the worker saw it. */
    public static int wander(ServerLevel world, int bound, java.util.function.IntSupplier original) {
        var spawning = active(world);
        if (spawning == null || bound != REACH) return original.getAsInt();
        int index = spawning.group * STEPS * 4 + spawning.step++;
        return spawning.step > STEPS * 4 ? original.getAsInt() : spawning.running.steps[index];
    }

    private static Spawning active(ServerLevel world) {
        var runtime = MachineEngine.INSTALLED && world.getServer().isSameThread() ? Chronos.owner(world.getServer()) : null;
        return runtime == null || runtime.spawning().running == null ? null : runtime.spawning();
    }

    /** Sends off what this turn collected. */
    void send(int now) {
        for (var entry : fields.entrySet()) {
            var world = entry.getKey();
            var field = entry.getValue();
            if (field.turn != now || field.patches.isEmpty()) continue;
            var players = new ArrayList<Double>();
            for (var player : world.players()) if (!player.isSpectator()) {
                players.add(player.getX());
                players.add(player.getY());
                players.add(player.getZ());
            }
            var question = new Question(new Terrain.Ground(world, field.patches), field.patches.keySet().toLongArray(), field.categories, field.habits.clone(),
                    players.stream().mapToDouble(value -> value).toArray(), world.random.nextLong());
            field.patches = new Long2ObjectOpenHashMap<>();
            field.out++;
            var area = new PredictionLane.Area(world.dimension().location().toString(), 0, 0);
            runtime.lane().request(new PredictionLane.Priority(area, now, 0, 0, SOURCE), now, Spawning::search, () -> question, answer -> {
                field.out--;
                if (answer.failure() == null) {
                    failures = 0;
                    field.answers.add(answer.value());
                } else if (!answer.failure().equals("closed") && ++failures == 3)
                    com.mojang.logging.LogUtils.getLogger().error("Chronos returned natural spawning to the game: {}", answer.failure());
            });
        }
    }

    void close() { fields.clear(); }

    private static Starts search(Question question) {
        var random = new SplittableRandom(question.seed);
        var found = new HashMap<Long, List<Start>>();
        var cursor = new BlockPos.MutableBlockPos();
        for (long chunk : question.chunks) for (int rest = question.categories; rest != 0; rest &= rest - 1) {
            var start = search(question, chunk, CATEGORIES[Integer.numberOfTrailingZeros(rest)], random, cursor);
            if (start != null) found.computeIfAbsent(chunk, ignored -> new ArrayList<>(2)).add(start);
        }
        return new Starts(found);
    }

    // One start in one chunk, chosen the way the game does: any column, any height up to its surface.
    private static Start search(Question question, long chunk, MobCategory category, SplittableRandom random, BlockPos.MutableBlockPos cursor) {
        var ground = question.ground;
        int habit = question.habits[category.ordinal()], floor = ground.getMinBuildHeight();
        int x = ChunkPos.getX(chunk) * 16 + random.nextInt(16), z = ChunkPos.getZ(chunk) * 16 + random.nextInt(16);
        int y = floor + random.nextInt(ground.surface(x, z) - floor + 1);
        if (y < floor + 1 || solid(ground, ground.at(x, y, z), cursor.set(x, y, z))) return null;
        var steps = new byte[GROUPS * STEPS * 4];
        int groups = 0;
        for (int group = 0; group < GROUPS; group++) {
            int east = x, south = z;
            boolean standing = false;
            for (int step = 0; step < STEPS; step++) {
                int index = (group * STEPS + step) * 4;
                for (int draw = 0; draw < 4; draw++) steps[index + draw] = (byte) random.nextInt(REACH);
                east += steps[index] - steps[index + 1];
                south += steps[index + 2] - steps[index + 3];
                standing = standing || distant(question.players, east + .5, y, south + .5) && stands(ground, habit, cursor, east, y, south);
            }
            if (standing) groups |= 1 << group;
        }
        return groups == 0 ? null : new Start(category, new BlockPos(x, y, z), groups, steps);
    }

    // Nothing spawns within 24 blocks of the nearest player, or where there is no player at all.
    private static boolean distant(double[] players, double x, double y, double z) {
        for (int index = 0; index < players.length; index += 3) {
            double east = players[index] - x, up = players[index + 1] - y, south = players[index + 2] - z;
            if (east * east + up * up + south * south <= 576) return false;
        }
        return players.length > 0;
    }

    private static boolean solid(Terrain.Ground ground, BlockState state, BlockPos pos) {
        try {
            return state.isRedstoneConductor(ground, pos);
        } catch (RuntimeException unclear) {
            return false;
        }
    }

    /** Whether any mob with these habits might fit here. When in doubt the server gets to decide. */
    private static boolean stands(Terrain.Ground ground, int habit, BlockPos.MutableBlockPos cursor, int x, int y, int z) {
        if ((habit & ANYWHERE) != 0 || !ground.known(x, z)) return true;
        var state = ground.at(x, y, z);
        var fluid = state.getFluidState();
        if (!fluid.isEmpty()) return (habit & WATER) != 0 && fluid.is(FluidTags.WATER) || (habit & LAVA) != 0 && fluid.is(FluidTags.LAVA);
        if ((habit & GROUND) == 0) return false;
        var below = ground.at(x, y - 1, z);
        if (below.isAir() || below.getBlock() instanceof LiquidBlock) return false;
        return open(ground, state, cursor.set(x, y, z)) && open(ground, ground.at(x, y + 1, z), cursor.set(x, y + 1, z));
    }

    private static boolean open(Terrain.Ground ground, BlockState state, BlockPos pos) {
        if (state.isAir()) return true;
        if (state.isSignalSource() || !state.getFluidState().isEmpty() || state.is(BlockTags.PREVENT_MOB_SPAWNING_INSIDE)) return false;
        try {
            return !state.isCollisionShapeFullBlock(ground, pos);
        } catch (RuntimeException unclear) {
            return true;
        }
    }
}
