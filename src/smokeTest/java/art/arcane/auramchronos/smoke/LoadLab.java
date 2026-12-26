package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.LockSupport;

/** One loaded world, run through the same demand with Chronos off, on, and on with every factory worker held up. */
@Mod.EventBusSubscriber(modid = "auramchronos_smoke")
public final class LoadLab {
    private static final BlockPos HUB = new BlockPos(8, LoadArena.FLOOR, 8), YARD = new BlockPos(512, LoadArena.FLOOR, 0),
            MARKET = new BlockPos(512, LoadArena.FLOOR, 1024), DEPOT = new BlockPos(-512, LoadArena.FLOOR, 1024);
    private static final int MACHINES = Integer.getInteger("lab.load.machines", 2800), MOBS = Integer.getInteger("lab.load.mobs", 600),
            GRIDS = Integer.getInteger("lab.load.grids", 144), SHOP = Integer.getInteger("lab.load.shop", 540), PIPES = Integer.getInteger("lab.load.pipes", 48), HANDS = Integer.getInteger("lab.load.hands", 4), WARM = Integer.getInteger("lab.load.warm", 8), SECONDS = Integer.getInteger("lab.load.seconds", 28);

    /** Chronos state, workers (0 keeps the default), factory demand and how long each factory job is held. */
    private record Phase(String name, boolean chronos, int workers, boolean demand, int hold, boolean warm) {}
    private static final Map<String, Phase> PHASES = new LinkedHashMap<>();
    static {
        for (var phase : List.of(new Phase("prime-off", false, 0, true, 0, true), new Phase("prime-on", true, 0, true, 0, true),
                new Phase("off", false, 0, true, 0, true), new Phase("quiet", true, 0, false, 0, true),
                new Phase("busy", true, 0, true, 0, true), new Phase("held", true, 0, true, 200, true),
                new Phase("recover", true, 0, true, 0, false), new Phase("held2", true, 2, true, 200, true),
                new Phase("held8", true, 8, true, 200, true), new Phase("trouble", true, 0, true, 200, true))) PHASES.put(phase.name, phase);
    }

    public interface Nearness { void chronosSmoke$near(boolean near); }
    private static volatile LoadLab active;
    private static volatile String current = "";
    public static volatile int hold;

    private final MinecraftServer server;
    private final ServerLevel world;
    private final LoadArena arena = new LoadArena(HUB);
    private final LoadFactory factory = new LoadFactory(MACHINES);
    private final List<LoadGrid> grids = new ArrayList<>();
    private final LoadShop shop = new LoadShop();
    private final List<LoadPipes> pipes = new ArrayList<>();
    private final int depots = net.minecraftforge.fml.ModList.get().isLoaded("mekanism") ? PIPES : 0;
    private final List<LoadHand> hands = new ArrayList<>();
    private final List<Phase> plan = new ArrayList<>();
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final Map<Mob, Vec3> positions = new HashMap<>();
    /** One of the longest ticks, how far into the phase it came, and what the time went to. */
    private record Slow(double millis, double ran, double collecting, double seconds, double ourCores, double otherCores, Map<String, Double> spent, List<String> seen) {}
    /** Everything measured under one name, over however many times that phase ran. */
    private static final class Pass {
        final Map<String, long[]> costs = new TreeMap<>();
        final Map<String, LongAdder> kernels = new ConcurrentHashMap<>();
        final Map<String, Long> notes = new ConcurrentHashMap<>();
        final Map<String, List<Double>> waits = new TreeMap<>();
        final List<Double> ticks = new ArrayList<>(), busy = new ArrayList<>(), others = new ArrayList<>(), peaks = new ArrayList<>();
        final Map<String, Double> lane = new TreeMap<>();
        final List<Slow> slowest = new ArrayList<>();
        final int[] made;
        long moved, sorted, shop;
        int oldest, waiting;
        double walked;
        Pass(int groups) { made = new int[groups]; }
    }
    private final Map<String, Pass> passes = new HashMap<>();
    private Pass pass = new Pass(0);
    private Map<String, long[]> costs = pass.costs;
    private volatile Map<String, LongAdder> kernels = pass.kernels;
    private volatile Map<String, Long> notes = pass.notes;
    private Map<String, List<Double>> waits = pass.waits;
    private List<Double> ticks = pass.ticks, busy = pass.busy;
    private final com.sun.management.OperatingSystemMXBean machine =
            (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
    private final java.lang.management.ThreadMXBean clock = java.lang.management.ManagementFactory.getThreadMXBean();
    private long busyStart, collected, ourStart;
    /** Cores other programs were using a moment ago, measured four times a second, and every reading of this phase. */
    private volatile double otherCores;
    private final java.util.Queue<Double> company = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Times when digging could not be expected to work, by name. */
    private final Map<String, long[]> windows = new LinkedHashMap<>();
    private final Map<String, Long> spentBefore = new HashMap<>();
    private final List<java.lang.management.GarbageCollectorMXBean> collectors = java.lang.management.ManagementFactory.getGarbageCollectorMXBeans();
    private int setup, step = -1, oldest, waiting;
    private volatile boolean measuring;
    private boolean feeding = true;
    private long phaseStart;
    private volatile long tickStart;
    /** What the server thread was doing whenever a tick had already taken a quarter of a second. */
    private final java.util.Queue<String> seen = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private int[] craftsBefore;
    private Map<String, Long> laneBefore = Map.of();
    private long movedBefore, sortedBefore, shopBefore;
    private double walked;

    private LoadLab(MinecraftServer server) {
        this.server = server;
        world = server.overworld();
        // Both sides run once unrecorded first, or whichever went first would be paying for compilation.
        for (var name : ("prime-off,prime-on," + System.getProperty("lab.load.phases", "off,quiet,busy,held,recover")).split(",")) plan.add(PHASES.get(name));
    }

    static void begin(MinecraftServer server) { active = new LoadLab(server); }

    private static final int STAY = 200;
    private record Arrival(Mob mob, int tick) {}
    // World generation adds its mobs from threads of its own.
    private final java.util.Queue<Arrival> arrivals = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /** Natural spawning runs all the time. What it makes is counted and leaves after a while, as mobs do when players move about. */
    @SubscribeEvent public static void spawned(net.minecraftforge.event.entity.living.MobSpawnEvent.FinalizeSpawn event) {
        if (active == null || event.getSpawnType() == net.minecraft.world.entity.MobSpawnType.COMMAND) return;
        note("spawned " + event.getSpawnType().name().toLowerCase(java.util.Locale.ROOT) + " " + event.getEntity().getType().getCategory().getName());
        active.arrivals.add(new Arrival(event.getEntity(), active.server.getTickCount()));
    }
    public static String phase() { return current; }
    static boolean running() { return active != null; }

    /** Server thread time spent on one family, however it was spent. */
    public static void spend(String family, long nanos) {
        var lab = active;
        if (lab == null || !lab.measuring || !lab.server.isSameThread()) return;
        var cost = lab.costs.computeIfAbsent(family, ignored -> new long[2]);
        cost[0] += nanos;
        cost[1]++;
    }

    public static void machine(net.minecraft.world.level.block.entity.BlockEntity machine, long nanos) {
        if (active != null && active.measuring) spend(machine instanceof art.arcane.auramchronos.Thermal.Station ? "thermal" : LoadShop.kind(machine), nanos);
    }

    /** Counts a heavy kernel where it runs. */
    public static void kernel(String family) {
        var lab = active;
        if (lab == null || !lab.measuring) return;
        var thread = lab.server.isSameThread() ? "server" : Thread.currentThread().getName().startsWith("Chronos-") ? "worker" : "other";
        lab.kernels.computeIfAbsent(family + "." + thread, ignored -> new LongAdder()).increment();
    }

    /** Counts something that happened to gameplay, as opposed to work that was done. */
    public static void note(String what) {
        var lab = active;
        if (lab != null && lab.measuring) lab.notes.merge(what, 1L, Long::sum);
    }

    public static void waited(String kind, double millis) {
        var lab = active;
        if (lab != null && lab.measuring && lab.server.isSameThread()) lab.waits.computeIfAbsent(kind, ignored -> new ArrayList<>()).add(millis);
    }

    public static void finishing(Object machine) { if (active != null) active.factory.beforeFinish(machine); }
    // Forge reads every signature here, and Thermal may not be installed.
    public static void finished(Object machine, Object recipe) {
        if (active != null) active.factory.afterFinish(machine, recipe);
    }

    private void command(String text) {
        if (server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), text) == 0)
            throw new AssertionError("Command failed: " + text);
    }

    private List<ChunkPos> chunks() {
        var chunks = new ArrayList<ChunkPos>();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) chunks.add(new ChunkPos((HUB.getX() >> 4) + x, (HUB.getZ() >> 4) + z));
        for (int group = 0; group < factory.groups; group++) chunks.add(LoadFactory.chunk(YARD, group));
        for (int grid = 0; grid < GRIDS; grid++) chunks.add(new ChunkPos(corner(grid)));
        for (int group = 0; group < LoadShop.groups(SHOP); group++) chunks.add(LoadShop.chunk(MARKET, group));
        for (int group = 0; group < depots; group++) chunks.add(new ChunkPos(depot(group)));
        return chunks;
    }

    // Rows of twelve chunks, west of the mobs.
    private static BlockPos corner(int grid) { return new BlockPos(-512 + grid / 4 % 12 * 32 + 6, LoadArena.FLOOR + 3, grid % 4 * 4 + 1 - grid / 48 * 64); }

    private static BlockPos depot(int group) { return new BlockPos(DEPOT.getX() + group % 8 * 32 + 2, LoadArena.FLOOR + 3, DEPOT.getZ() + group / 8 * 32 + 4); }

    private boolean prepare() {
        world.resetEmptyTime();
        if (setup == 0) {
            command("chronos off");
            for (var chunk : chunks()) world.setChunkForced(chunk.x, chunk.z, true);
            var far = new ChunkPos(corner(0));
            if (GRIDS > 0) nether().setChunkForced(far.x, far.z, true);
            var rules = world.getGameRules();
            rules.getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
            rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, server);
            rules.getRule(GameRules.RULE_MAX_ENTITY_CRAMMING).set(0, server);
            for (int hand = 0; hand < HANDS; hand++) hands.add(new LoadHand(server, HUB.offset(hand % 2 * 6 - 3, 6, hand / 2 * 6 - 3)));
        }
        if (setup++ < 40) return false;
        for (var chunk : chunks()) if (!world.shouldTickBlocksAt(chunk.toLong()) || !world.areEntitiesLoaded(chunk.toLong())) return false;
        nether().resetEmptyTime();
        if (GRIDS > 0 && !nether().shouldTickBlocksAt(corner(0))) return false;
        if (setup == 0x10000) throw new AssertionError("Chunks never became ready");
        for (int hand = 0; hand < hands.size(); hand++) if (!hands.get(hand).join(server, "digger" + hand)) return false;
        if (arena.mobs.isEmpty()) {
            // Animals that came with the terrain would only blur the numbers.
            for (var stray : new ArrayList<>(world.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Mob.class), mob -> true))) stray.discard();
            arena.build(world);
            factory.build(world, YARD, MACHINES);
            arena.populate(world, MOBS);
            for (int grid = 0; grid < GRIDS; grid++) grids.add(new LoadGrid(grid == 0 ? nether() : world, world, corner(grid), grid));
            grids.forEach(LoadGrid::build);
            shop.build(world, MARKET, SHOP);
            for (int group = 0; group < depots; group++) pipes.add(new LoadPipes(world, depot(group), group));
            pipes.forEach(LoadPipes::build);
            report.put("shop", shop.census());
            setup = 40;
            return false;
        }
        if (setup == 60) hands.forEach(hand -> hand.settle(world));
        if (setup == 60) skipPreparation();
        if (setup < 100) return false;
        if (setup < 400 && !grids.stream().allMatch(LoadGrid::ready)) return false;
        if (!grids.stream().allMatch(LoadGrid::ready)) throw new AssertionError("A grid never came online");
        for (var hand : hands) {
            hand.tend(world);
            hand.start();
        }
        return true;
    }

    // A new world prepares landing places in seven dimensions, once. That is not part of this load.
    private void skipPreparation() {
        try {
            var worlds = Class.forName("art.arcane.auram.origin.OriginPreparation").getDeclaredField("WORLDS");
            worlds.setAccessible(true);
            ((Map<?, ?>) worlds.get(null)).remove(server);
        } catch (ReflectiveOperationException absent) {
            // Only the full pack has this.
        }
    }

    private java.util.concurrent.CompletableFuture<Void> reload;
    private final List<String> events = new ArrayList<>();
    private int chapter, obstructed, obstructedAt;
    private long chapterStart;


    /** Each chapter disturbs work that is still being held by the workers. The ledger has to agree afterwards. */
    private boolean trouble() {
        double seconds = (System.nanoTime() - chapterStart) / 1e9;
        var unloaded = java.util.stream.IntStream.range(0, Math.min(LoadFactory.ALONE, factory.groups)).boxed().toList();
        switch (chapter) {
            case 0 -> { if (seconds < 3) return false; int count = Math.min(28, MACHINES);
                events.add("replaced " + count + " machines, " + factory.replace(world, Math.min(28, MACHINES - count), count) + " of them waiting or running"); }
            case 1 -> {
                if (seconds < 3) return false;
                obstructed = arena.obstruct(world, 24);
                obstructedAt = server.getTickCount();
                if (!grids.isEmpty()) grids.get(0).link(false);
                events.add("cut the quantum link");
            }
            case 2 -> {
                if (seconds < 4) return false;
                if (!grids.isEmpty() && grids.get(0).joined()) throw new AssertionError("The cut link still works");
                if (!grids.isEmpty()) grids.get(0).link(true);
            }
            case 3 -> {
                // A slow server gives mobs fewer turns in the same time, so this counts turns.
                if (seconds < 6 || server.getTickCount() - obstructedAt < 160) return false;
                var others = new TreeMap<String, Integer>();
                int rerouted = arena.rerouted(world, others);
                events.add(rerouted + " of " + obstructed + " mobs left a route a wall was dropped on (the rest: " + others + ")");
                if (obstructed > 0 && rerouted == 0) throw new AssertionError("No blocked mob found another way: " + others);
                if (!grids.isEmpty() && !grids.get(0).joined()) throw new AssertionError("The restored link does not work");
                events.add("restored the quantum link");
                feeding = false;
                for (int group : unloaded) world.setChunkForced(factory.home(group).x, factory.home(group).z, false);
            }
            case 4 -> {
                for (int group : unloaded) if (world.getChunkSource().getChunkNow(factory.home(group).x, factory.home(group).z) != null) {
                    if (seconds > 60) throw new AssertionError("Chunk never unloaded: " + factory.home(group));
                    return false;
                }
                events.add("unloaded " + unloaded.size() + " working chunks");
                for (int group : unloaded) world.setChunkForced(factory.home(group).x, factory.home(group).z, true);
            }
            case 5 -> {
                for (int group : unloaded) if (!world.shouldTickBlocksAt(factory.home(group).toLong()) || !world.areEntitiesLoaded(factory.home(group).toLong())) return false;
                factory.rebind(world);
                feeding = true;
                events.add("loaded them again");
            }
            case 6 -> {
                if (seconds < 4) return false;
                long begun = System.nanoTime();
                reload = server.reloadResources(server.getPackRepository().getSelectedIds());
                windows.put("reload", new long[]{begun, System.nanoTime()});
            }
            case 7 -> { if (!reload.isDone()) return false; reload.join(); factory.reloaded(); events.add("reloaded recipes"); }
            case 8 -> { if (seconds < 4) return false; command("chronos off"); windows.put("switchedOff", new long[]{System.nanoTime(), Long.MAX_VALUE}); }
            case 9 -> { if (seconds < 3) return false; command("chronos on"); windows.get("switchedOff")[1] = System.nanoTime(); events.add("switched off and on"); }
            case 10 -> { if (seconds < 4) return false; hold = 0; feeding = false; events.add("released the held jobs"); }
            default -> { return seconds > 8; }
        }
        chapter++;
        chapterStart = System.nanoTime();
        return false;
    }

    private void checkpoint() throws IOException {
        var saved = LoadFactory.contents(world, factory.units.stream().map(unit -> unit.pos).toList());
        net.minecraft.nbt.NbtIo.write(saved, Path.of("load-machines.nbt").toFile());
    }

    /** A cold start without Chronos must find exactly the machines that were saved. */
    static void verify(MinecraftServer server, Path file) throws IOException {
        var saved = net.minecraft.nbt.NbtIo.read(file.toFile());
        var places = saved.getAllKeys().stream().map(key -> BlockPos.of(Long.parseLong(key))).toList();
        var world = server.overworld();
        for (var pos : places) world.getChunkAt(pos);
        var found = LoadFactory.contents(world, places);
        int wrong = 0;
        for (var key : saved.getAllKeys()) if (!saved.get(key).equals(found.get(key)) && wrong++ < 5)
            System.out.println("Chronos load: " + BlockPos.of(Long.parseLong(key)) + " saved " + saved.get(key) + " found " + found.get(key));
        if (wrong > 0) throw new AssertionError(wrong + " machines changed across a restart");
        Files.writeString(Path.of("chronos-pass.txt"), places.size() + " machines survived a cold restart\n");
        server.halt(false);
    }

    private ServerLevel nether() { return server.getLevel(Level.NETHER); }
    private long moved() { return grids.stream().mapToLong(LoadGrid::moved).sum(); }
    private long sorted() { return pipes.stream().mapToLong(LoadPipes::moved).sum(); }

    private void enter() {
        var phase = plan.get(step);
        measuring = false;
        hold = 0;
        // Recovery starts with whatever the held phase left waiting.
        if (phase.warm) factory.drain();
        if (phase.warm) command(phase.chronos ? "chronos on" : "chronos off");
        if (phase.warm && phase.chronos) command("chronos workers " + (phase.workers == 0 ? Math.max(4, Runtime.getRuntime().availableProcessors() / 2) : phase.workers));
        hold = phase.hold;
        phaseStart = chapterStart = System.nanoTime();
        System.out.println("Chronos load: " + java.time.LocalTime.now().withNano(0) + " " + phase);
    }

    /** Time each family cost in the lane so far, on the server thread and on workers. */
    private Map<String, Long> lane() {
        var spent = new TreeMap<String, Long>();
        MachineEngine.status(world).forEach((key, value) -> { if (key.startsWith("late.") && key.endsWith("Nanos")) spent.put(key.substring(5), value); });
        return spent;
    }

    private long collecting() { return collectors.stream().mapToLong(java.lang.management.GarbageCollectorMXBean::getCollectionTime).sum(); }

    // The five longest ticks of a phase explain its worst decisions better than any average.
    private void remember(double elapsed, double seconds) {
        var slowest = pass.slowest;
        if (slowest.size() == 5 && slowest.get(4).millis >= elapsed) return;
        var spent = new TreeMap<String, Double>();
        costs.forEach((name, cost) -> {
            double millis = (cost[0] - spentBefore.getOrDefault(name, 0L)) / 1e6;
            if (millis >= 1) spent.put(name, millis);
        });
        slowest.add(new Slow(elapsed, busy.get(busy.size() - 1), collecting() - collected, seconds, (machine.getProcessCpuTime() - ourStart) / 1e6 / elapsed, otherCores, spent, List.copyOf(seen)));
        slowest.sort(java.util.Comparator.comparingDouble(Slow::millis).reversed());
        if (slowest.size() > 5) slowest.remove(5);
    }

    // A stalled thread is either busy, waiting for something, or waiting for a core. Its state and stack tell which.
    // Waiting is never right in the middle of a tick, so that is written down at once.
    private void lookout() {
        var thread = server.getRunningThread();
        var watcher = new Thread(() -> {
            long looked = System.nanoTime();
            machine.getCpuLoad();
            machine.getProcessCpuLoad();
            while (thread.isAlive()) {
                if (System.nanoTime() - looked > 250_000_000) {
                    looked = System.nanoTime();
                    otherCores = Math.max(0, machine.getCpuLoad() - machine.getProcessCpuLoad()) * Runtime.getRuntime().availableProcessors();
                    if (measuring) company.add(otherCores);
                }
                long start = tickStart;
                boolean late = System.nanoTime() - start > 250_000_000;
                if (measuring && start != 0 && seen.size() < 40 && (late || thread.getState() != Thread.State.RUNNABLE)) {
                    long asked = System.nanoTime();
                    var info = clock.getThreadInfo(thread.getId(), 60);
                    var frames = java.util.Arrays.stream(info.getStackTrace()).limit(24).map(frame -> frame.getClassName() + "." + frame.getMethodName()).toList();
                    if (tickStart == start) seen.add((asked - start) / 1_000_000 + " ms, seen after " + (System.nanoTime() - asked) / 1_000_000 + " ms, " + info.getThreadState()
                            + (info.getLockName() == null ? "" : " on " + info.getLockName() + " held by " + info.getLockOwnerName()) + ": " + String.join(" < ", frames));
                }
                java.util.concurrent.locks.LockSupport.parkNanos(10_000_000);
            }
        }, "lab-lookout");
        watcher.setDaemon(true);
        watcher.setPriority(Thread.MAX_PRIORITY);
        watcher.start();
    }

    private void measure() {
        var name = plan.get(step).name;
        // A phase that runs again adds to what it measured before, so a busy spell on this machine hits both sides.
        if (!passes.containsKey(name)) passes.put(name, new Pass(factory.groups));
        pass = passes.get(name);
        ticks = pass.ticks;
        busy = pass.busy;
        costs = pass.costs;
        kernels = pass.kernels;
        notes = pass.notes;
        waits = pass.waits;
        oldest = waiting = 0;
        walked = 0;
        company.clear();
        positions.clear();
        craftsBefore = factory.crafts.clone();
        laneBefore = lane();
        movedBefore = moved();
        sortedBefore = sorted();
        shopBefore = shop.made;
        current = name;
        art.arcane.auramchronos.Patch.clear();
        measuring = true;
    }

    private static Map<String, Object> spread(List<Double> values) {
        if (values.isEmpty()) return Map.of("count", 0);
        var sorted = values.stream().sorted().toList();
        var row = new LinkedHashMap<String, Object>();
        row.put("count", sorted.size());
        row.put("mean", values.stream().mapToDouble(value -> value).average().orElse(0));
        row.put("p50", sorted.get(sorted.size() / 2));
        row.put("p99", sorted.get(Math.min(sorted.size() - 1, (int) Math.ceil(sorted.size() * .99) - 1)));
        row.put("max", sorted.get(sorted.size() - 1));
        return row;
    }

    private void leave() {
        var phase = plan.get(step);
        measuring = false;
        current = "";
        var row = new LinkedHashMap<String, Object>();
        row.put("phase", phase);
        row.put("seconds", (System.nanoTime() - phaseStart) / 1e9);
        row.put("tick", spread(ticks));
        // The part of each tick the thread actually ran. Other programs on this Mac cannot inflate it.
        row.put("tickCpu", spread(busy));
        row.put("slowest", pass.slowest);
        var digs = hands.stream().flatMap(hand -> List.copyOf(hand.digs).stream()).filter(dig -> dig.phase().equals(phase.name)).toList();
        row.put("dig", spread(digs.stream().map(LoadHand.Dig::breakMillis).toList()));
        row.put("ack", spread(digs.stream().map(LoadHand.Dig::ackMillis).toList()));
        row.put("reappeared", digs.stream().filter(LoadHand.Dig::reappeared).count());
        row.put("missedDigs", digs.stream().filter(LoadHand.Dig::missed).count());
        // The game stops the whole server while it reloads recipes, and Chronos cannot help while it is off. Anything else has no excuse.
        for (var window : windows.entrySet()) {
            long from = window.getValue()[0], to = window.getValue()[1];
            var inside = digs.stream().filter(dig -> dig.end() >= from && dig.start() <= to).toList();
            row.put(window.getKey(), Map.of("seconds", (to - from) / 1e9, "digs", inside.size(), "failed", inside.stream().filter(dig -> dig.missed() || dig.reappeared()).count()));
        }
        row.put("failedDigs", digs.stream().filter(dig -> dig.missed() || dig.reappeared())
                .filter(dig -> windows.values().stream().noneMatch(window -> dig.end() >= window[0] && dig.start() <= window[1])).count());
        var family = new TreeMap<String, Object>();
        costs.forEach((name, cost) -> family.put(name, Map.of("millisPerTick", cost[0] / 1e6 / ticks.size(), "calls", cost[1])));
        row.put("server", family);
        if (art.arcane.auramchronos.Patch.EVERY > 0) row.put("patches", art.arcane.auramchronos.Patch.report());
        var shares = new TreeMap<String, Double>();
        lane().forEach((name, spent) -> pass.lane.merge(name.replace("Nanos", ""), (spent - laneBefore.getOrDefault(name, 0L)) / 1e6, Double::sum));
        pass.lane.forEach((name, spent) -> shares.put(name, spent / ticks.size()));
        row.put("lane", shares);
        var counted = new TreeMap<String, Long>();
        kernels.forEach((name, count) -> counted.put(name, count.sum()));
        row.put("kernels", counted);
        row.put("notes", new TreeMap<>(notes));
        var routes = new TreeMap<String, Object>();
        waits.forEach((name, values) -> routes.put(name, spread(values)));
        row.put("waits", routes);
        var made = new ArrayList<Integer>();
        for (int group = 0; group < factory.groups; group++) made.add(pass.made[group] += factory.crafts[group] - craftsBefore[group]);
        int cores = Runtime.getRuntime().availableProcessors();
        pass.others.add(company.stream().mapToDouble(used -> used).average().orElse(0) * 100 / cores);
        pass.peaks.add(company.stream().mapToDouble(used -> used).max().orElse(0) * 100 / cores);
        // How much of this machine other programs were using, for each time the phase ran.
        row.put("othersCpu", pass.others);
        row.put("othersPeak", pass.peaks);
        row.put("crafts", made.stream().mapToInt(count -> count).sum());
        row.put("moved", pass.moved += moved() - movedBefore);
        row.put("sorted", pass.sorted += sorted() - sortedBefore);
        row.put("shopMade", pass.shop += shop.made - shopBefore);
        row.put("slowestGroup", made.stream().mapToInt(count -> count).min().orElse(0));
        row.put("oldestQuestion", pass.oldest = Math.max(pass.oldest, oldest));
        row.put("mostWaiting", pass.waiting = Math.max(pass.waiting, waiting));
        row.put("blocksWalked", pass.walked += walked);
        row.put("mobs", arena.alive());
        row.put("engine", MachineEngine.status(world));
        var wrong = factory.balance();
        grids.forEach(grid -> wrong.addAll(grid.balance()));
        pipes.forEach(line -> wrong.addAll(line.balance()));
        // Held work takes its time. Otherwise a machine with work and power gets going within a few seconds.
        if (phase.demand && phase.hold == 0) wrong.addAll(factory.stuck(120));
        if (net.minecraftforge.fml.ModList.get().isLoaded("roadarchitect")) {
            row.put("roads", LoadRoads.counts(world));
            wrong.addAll(LoadRoads.broken(world));
        }
        row.put("imbalance", wrong);
        // More than one level proves the comparators had something to follow.
        row.put("comparatorLevels", grids.size() > 1 ? grids.get(1).readings : List.of());
        if (phase.name.equals("trouble")) row.put("events", events);
        if (!phase.name.startsWith("prime")) report.put(phase.name, row);
        System.out.println("Chronos load: " + new GsonBuilder().create().toJson(row));
    }

    private void finish() throws IOException {
        hands.forEach(LoadHand::stop);
        checkpoint();
        Files.writeString(Path.of("load.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        Files.writeString(Path.of("chronos-pass.txt"), "Loaded world: " + report.keySet() + "\n");
        active = null;
        server.halt(false);
    }

    // Some mods keep threads alive after the server has stopped. This world must not hold the machine for them.
    static void leave(int code) {
        var thread = new Thread(() -> {
            LockSupport.parkNanos(45_000_000_000L);
            System.exit(code);
        }, "lab-exit");
        var last = new Thread(() -> {
            LockSupport.parkNanos(75_000_000_000L);
            Runtime.getRuntime().halt(code);
        }, "lab-halt");
        for (var guard : List.of(thread, last)) {
            guard.setDaemon(true);
            guard.start();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void start(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || active == null) return;
        active.seen.clear();
        active.tickStart = System.nanoTime();
        active.busyStart = active.clock.getCurrentThreadCpuTime();
        active.collected = active.collecting();
        active.ourStart = active.machine.getProcessCpuTime();
        active.spentBefore.clear();
        active.costs.forEach((name, cost) -> active.spentBefore.put(name, cost[0]));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void tick(TickEvent.ServerTickEvent event) throws IOException {
        var lab = active;
        if (lab == null || event.phase != TickEvent.Phase.END || event.getServer() != lab.server) return;
        try {
            advance(lab);
        } catch (Throwable problem) {
            leave(1);
            throw problem;
        }
    }

    private static void advance(LoadLab lab) throws IOException {
        lab.nether().resetEmptyTime();
        double elapsed = (System.nanoTime() - lab.tickStart) / 1e6;
        lab.tickStart = 0;
        if (lab.step < 0) {
            if (!lab.prepare()) return;
            lab.step = 0;
            lab.lookout();
            lab.enter();
            return;
        }
        var phase = lab.plan.get(lab.step);
        double seconds = (System.nanoTime() - lab.phaseStart) / 1e9;
        int warm = phase.warm ? WARM : 0;
        if (lab.measuring) {
            lab.ticks.add(elapsed);
            lab.busy.add((lab.clock.getCurrentThreadCpuTime() - lab.busyStart) / 1e6);
            lab.remember(elapsed, seconds);
            if (lab.server.getTickCount() % 10 == 0) {
                lab.walked += lab.arena.travelled(lab.positions);
                var status = MachineEngine.status(lab.world);
                lab.oldest = Math.max(lab.oldest, status.getOrDefault("late.oldest", 0L).intValue());
                lab.waiting = Math.max(lab.waiting, status.getOrDefault("late.waiting", 0L).intValue());
            }
        } else if (seconds >= warm) lab.measure();
        for (var grid : lab.grids) if (grid.metered()) grid.read(lab.server.getTickCount());
        if (lab.feeding) lab.factory.feed(phase.demand);
        if (lab.feeding) lab.shop.feed(phase.demand);
        if (phase.demand && lab.feeding && lab.server.getTickCount() % 10 == 0) lab.grids.forEach(LoadGrid::feed);
        if (phase.demand && lab.feeding && lab.server.getTickCount() % 10 == 5) lab.pipes.forEach(LoadPipes::feed);
        while (!lab.arrivals.isEmpty() && lab.server.getTickCount() - lab.arrivals.peek().tick > STAY) lab.arrivals.poll().mob.discard();
        if (lab.server.getTickCount() % 4 == 0) lab.hands.forEach(hand -> hand.tend(lab.world));
        if (phase.name.equals("trouble") ? !lab.trouble() : seconds < warm + SECONDS) return;
        lab.leave();
        if (++lab.step == lab.plan.size()) lab.finish();
        else lab.enter();
    }
}
