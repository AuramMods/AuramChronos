package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.Quiet;
import art.arcane.auramchronos.api.PredictionLane;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.item.crafting.Recipe;
import java.util.function.IntConsumer;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;

@Mod.EventBusSubscriber(modid = AuramChronos.MOD_ID)
public final class Chronos {
    public enum Site {
        FURNACE, SMOKER, DETECTOR, HOPPER, PICKUP, BOTTLES, EXPLORER, SURVEY,
        PRODUCTION;
        boolean explicit() {
            return switch (this) {
                case FURNACE, SMOKER, DETECTOR, HOPPER -> false;
                default -> true;
            };
        }
    }
    public enum Mode { OFF, OBSERVE, SHADOW, APPLY }
    public record Span(int tick, long start, long end, String dimension, int chunkX, int chunkZ,
                       long position, int lifetime, int slot, Site site, Mode mode, int size,
                       String input, String output, String reason, Double distance, PredictionLane.Timing prediction) {}
    private static final class Subject {
        final int lifetime;
        final int[] slots = new int[Site.values().length];
        Subject(int lifetime) { this.lifetime = lifetime; }
    }
    private static final class Stats {
        long calls, nanos, units;
        final Map<String, Long> outcomes = new HashMap<>();
    }
    private static final ThreadLocal<Chronos> OWNER = new ThreadLocal<>();
    private final MinecraftServer server;
    private final PredictionLane lane;
    final MachineBatches production;
    private final int workers;
    private final Operations catalog = new Operations();
    private final BlockBindings blocks = new BlockBindings(catalog);
    private final MachineReads reads = new MachineReads(this, catalog);
    public MachineReads reads() { return reads; }
    Mode mode(Site site) { return modes.get(site); }
    void disable(Site site) {
        modes.put(site, Mode.OFF);
    }
    private final CookingForecast forecasts = new CookingForecast();
    private Frame active;
    public static final class Frame {
        private final Frame previous;
        private final AbstractFurnaceBlockEntity machine;
        private final int burn, progress;
        private final Site site;
        private String reason;
        private Frame(Frame previous, AbstractFurnaceBlockEntity machine, int burn, int progress, Site site) {
            this.previous = previous;
            this.machine = machine;
            this.burn = burn;
            this.progress = progress;
            this.site = site;
            reason = burn == 0 && progress == 0 && machine.isEmpty() ? "idle-native-callback" : "native";
        }
        public String reason() { return reason; }
    }

    public Frame enter(AbstractFurnaceBlockEntity furnace, int burn, int progress, Site site) {
        return active = new Frame(active, furnace, burn, progress, site);
    }
    public void leave(Frame frame) { active = frame.previous; }
    public boolean advance(AbstractFurnaceBlockEntity machine, Recipe<?> recipe, int burn, int progress,
                           int duration, int nativeValue, IntConsumer store) {
        var frame = active;
        if (frame == null || frame.machine != machine || modes.get(frame.site) == Mode.OBSERVE) return false;
        if (frame.previous != null || frame.burn - 1 != burn || frame.progress != progress) {
            frame.reason = "interrupted";
            return false;
        }
        var operation = frame.site == Site.SMOKER ? blocks.smoker : blocks.furnace;
        if (!catalog.active(operation)) return false;
        var view = new BlockBindings.Cook(machine, recipe, new Quiet.Recipe(frame.burn, progress, duration, 1, 1, true), nativeValue, store);
        String rejection = operation.inspect(view);
        if (rejection != null) {
            frame.reason = rejection;
            return false;
        }
        var snapshot = operation.binding().capture(view);
        var delta = operation.compute(snapshot);
        if (delta.steps() == 0) {
            frame.reason = delta.stop().name();
            return false;
        }
        if (!operation.binding().valid(view, snapshot, delta)) {
            frame.reason = "mismatch";
            modes.put(frame.site, Mode.OFF);
            return false;
        }
        if (modes.get(frame.site) != Mode.APPLY) {
            frame.reason = "matched";
            if (workers > 0 && !forecasts.sample(machine, server.getTickCount(), snapshot, delta)) {
                frame.reason = "forecast-mismatch";
                modes.put(frame.site, Mode.OFF);
            }
            return false;
        }
        frame.reason = "eager";
        operation.binding().apply(view, delta);
        return true;
    }

    public boolean sleep(DaylightDetectorBlockEntity detector, long time) {
        var view = new BlockBindings.Detector(detector, time);
        var entry = blocks.detector;
        return modes.get(Site.DETECTOR) == Mode.APPLY && catalog.active(entry) && entry.inspect(view) == null
                && entry.binding().valid(view, time, entry.compute(entry.binding().capture(view)));
    }

    boolean clockQuiet(Level world) {
        return mode(Site.DETECTOR) == Mode.APPLY && catalog.active(blocks.detector)
                && blocks.detector.compute(world.getGameTime());
    }

    public boolean countdown(net.minecraft.world.level.block.entity.HopperBlockEntity hopper, int cooldown, boolean locked,
                             long time, java.util.function.Consumer<Quiet.Countdown> store) {
        if (modes.get(Site.HOPPER) != Mode.APPLY || !catalog.active(blocks.hopper)) return false;
        var view = new BlockBindings.Hopper(hopper, new Quiet.Cooldown(cooldown, locked, 1, time), store);
        var operation = blocks.hopper;
        if (operation.inspect(view) != null) return false;
        var input = operation.binding().capture(view);
        var delta = operation.compute(input);
        if (!operation.binding().valid(view, input, delta)) return false;
        operation.binding().apply(view, delta);
        return true;
    }
    private final String session = UUID.randomUUID().toString();
    private final Map<Long, Subject> subjects = new HashMap<>();
    private final EnumMap<Site, Stats> stats = new EnumMap<>(Site.class);
    private final EnumMap<Site, Mode> modes = new EnumMap<>(Site.class);
    private final ArrayList<Span> spans = new ArrayList<>();
    private final int limit;
    final EngineTrace trace;
    private long dropped;
    private int lifetime;

    // Only an AE2 bus asks for this, so the class stays unloaded without AE2.
    private Buses buses;
    Buses buses() {
        if (buses == null) buses = new Buses(this);
        return buses;
    }
    private final Perception perception = new Perception(this);
    Perception perception() { return perception; }
    private ExplorerBands.Cache maps;
    private SurfacePlan.Cache survey;

    SurfacePlan.Cache survey() {
        if (survey == null) survey = new SurfacePlan.Cache(lane, workers, new SurfaceCorners());
        return survey;
    }

    ExplorerBands.Cache maps() {
        if (maps == null) maps = new ExplorerBands.Cache(lane, workers);
        return maps;
    }

    private final Spawning spawning = new Spawning(this);
    Spawning spawning() { return spawning; }
    private final Routes routes = new Routes(this);
    Routes routes() { return routes; }

    @SubscribeEvent public static void reload(TagsUpdatedEvent event) {
        if (MachineEngine.INSTALLED && event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            Shelf.forget();
            var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) MachineEngine.reload(server);
        }
        var runtime = OWNER.get();
        if (runtime == null || event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) return;
    }

    private Chronos(MinecraftServer server, Mode mode, int limit, PredictionLane.Limits limits) {
        this.server = server;
        this.lane = new PredictionLane(limits, limit);
        production = new MachineBatches(lane);
        workers = limits.workers();
        this.limit = Math.min(65536, Math.max(0, limit));
        trace = MachineEngine.INSTALLED && this.limit > 0 ? new EngineTrace(server, this.limit) : null;
        for (Site site : Site.values()) {
            modes.put(site, site.explicit() ? Mode.OFF : mode);
            stats.put(site, new Stats());
        }
    }

    public static Chronos start(MinecraftServer server, Mode mode, int limit) {
        return start(server, mode, limit, PredictionLane.Limits.defaults(0));
    }

    record Settings(PredictionLane.Limits limits, int capture) {}

    static Settings engine(MinecraftServer server, boolean enabled, Settings settings) {
        if (!enabled) {
            var running = owner(server);
            if (running != null) settings = new Settings(running.lane.limits(), running.limit);
            start(server, Mode.OFF, 0);
            return settings;
        }
        var runtime = start(server, Mode.APPLY, settings.capture(), settings.limits());
        runtime.modes.replaceAll((site, prior) -> switch (site) {
            case PRODUCTION -> Mode.APPLY;
            default -> Mode.OFF;
        });
        return settings;
    }

    public static Chronos start(MinecraftServer server, Mode mode, int limit, PredictionLane.Limits limits) {
        if (!server.isSameThread()) throw new IllegalStateException("Not server owner");
        var old = OWNER.get();
        if (old != null) {
            old.lane.close();
            old.routes.close();
            Roads.close();
        }
        OWNER.remove();
        if (mode == Mode.OFF) return null;
        Chronos runtime = new Chronos(server, mode, limit, limits);
        OWNER.set(runtime);
        return runtime;
    }

    public static Chronos current(Level level, Site site) {
        Chronos runtime = OWNER.get();
        if (runtime == null || runtime.modes.get(site) == Mode.OFF || !(level instanceof ServerLevel world)
                || runtime.server != world.getServer()) return null;
        return runtime;
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        if (MachineEngine.INSTALLED) MachineEngine.enable(event.getServer().overworld(), false);
        var runtime = OWNER.get();
        if (runtime != null && runtime.server == event.getServer()) start(runtime.server, Mode.OFF, 0);
    }

    PredictionLane lane() { return lane; }

    // Under load the server spends little on landing answers. With time to spare it may catch up a bit faster.
    private static long landingBudget(MinecraftServer server) {
        return (long) (Math.max(2, Math.min(8, (50 - server.getAverageTickTime()) / 4)) * 1_000_000);
    }

    @SubscribeEvent
    public static void dispatch(TickEvent.ServerTickEvent event) {
        var runtime = OWNER.get();
        if (runtime == null || runtime.server != event.getServer()) return;
        if (event.phase == TickEvent.Phase.START) {
            // The server only counts this turn after this event. Questions asked here leave with the landing below, so a
            // worker has the whole turn to answer them.
            Roads.turn();
            if (runtime.buses != null) runtime.buses.turn(runtime.server.getTickCount() + 1);
            if (runtime.workers > 0) runtime.lane.land(runtime.server.getTickCount(), landingBudget(runtime.server));
            return;
        }
        int now = runtime.server.getTickCount();
        runtime.lane.expire(now);
        if (MachineEngine.INSTALLED) {
            runtime.production.prepare(now);
            MachineEngine.prepareAreas(runtime.server, runtime.lane, now);
        } else runtime.forecasts.prepare(runtime.lane, now);
        runtime.routes.sweep(now);
        if (runtime.workers > 0) runtime.spawning.send(now);
        runtime.lane.dispatch();
    }

    public boolean recording() { return spans.size() < limit; }
    int workers() { return workers; }

    boolean capturing() { return limit > 0; }

    public void record(Level level, BlockPos pos, Object key, Site site, long start, long end,
                       int size, String input, String output, String reason) {
        record(level, pos, key, site, start, end, size, input, output, reason, null);
    }

    void record(Level level, BlockPos pos, Object key, Site site, long start, long end,
                        int size, String input, String output, String reason, PredictionLane.Timing timing) {
        Stats totals = stats.get(site);
        totals.calls++;
        totals.outcomes.merge(reason, 1L, Long::sum);
        totals.units += size;
        totals.nanos += end - start;
        if (!recording()) {
            if (limit != 0) dropped++;
            return;
        }
        Subject subject = subjects.computeIfAbsent(((Lifetime) key).auramchronos$chronosLifetime(), ignored -> new Subject(++lifetime));
        double distance = distance(level, pos);
        spans.add(new Span(server.getTickCount(), start, end, level.dimension().location().toString(),
                pos.getX() >> 4, pos.getZ() >> 4, pos.asLong(), subject.lifetime, ++subject.slots[site.ordinal()],
                site, modes.get(site), size, input, output, reason, Double.isFinite(distance) ? distance : null, timing));
    }

    static double distance(Level level, BlockPos pos) {
        double distance = Double.POSITIVE_INFINITY, x = pos.getX() + .5, y = pos.getY() + .5, z = pos.getZ() + .5;
        var players = level.players();
        for (int index = 0; index < players.size(); index++) distance = Math.min(distance, players.get(index).distanceToSqr(x, y, z));
        return Math.sqrt(distance);
    }

    private static final Map<net.minecraft.resources.ResourceKey<Level>, String> DIMENSIONS = new java.util.concurrent.ConcurrentHashMap<>();
    static PredictionLane.Area area(Level level, BlockPos pos) {
        return new PredictionLane.Area(DIMENSIONS.computeIfAbsent(level.dimension(), key -> key.location().toString()), pos.getX() >> 4, pos.getZ() >> 4);
    }

    public void export(Path file) throws IOException {
        write(file, snapshot());
    }

    static void write(Path file, Map<String, Object> snapshot) throws IOException {
        try (var writer = Files.newBufferedWriter(file)) {
            new Gson().toJson(snapshot, writer);
        }
    }

    Map<String, Object> snapshot() {
        var totals = new EnumMap<Site, Object>(Site.class);
        stats.forEach((site, counters) -> totals.put(site, Map.of("calls", counters.calls, "units", counters.units,
                "nanos", counters.nanos, "outcomes", Map.copyOf(counters.outcomes))));
        var result = new HashMap<String, Object>(Map.of("session", session, "dropped", dropped, "stats", totals, "spans", List.copyOf(spans),
                "lane", lane.status(), "modes", Map.copyOf(modes), "forecasts", forecasts.status(),  "routes", routes.snapshot()));
        if (MachineEngine.INSTALLED) result.put("production", production.counts());
        if (trace != null) result.put("engine", trace.snapshot(MachineEngine.catalog(server)));
        if (capturing()) result.put("admissions", lane.admissions());
        return result;
    }

    static Chronos owner(MinecraftServer server) {
        var current = OWNER.get();
        return current != null && current.server == server ? current : null;
    }

    static void configure(MinecraftServer server, Site target, Mode mode, UnaryOperator<PredictionLane.Limits> adjust, Integer capture) {
        var old = owner(server);
        if (old != null && MachineEngine.INSTALLED) MachineEngine.settleAll(server);
        var next = new EnumMap<Site, Mode>(Site.class);
        for (Site site : Site.values()) {
            Mode prior = old == null ? Mode.OFF : old.modes.get(site);
            boolean select = target == site || target == null && (!site.explicit() || mode == Mode.OFF);
            next.put(site, mode != null && select ? mode : prior);
        }
        var limits = old == null ? PredictionLane.Limits.defaults(0) : old.lane.limits();
        if (adjust != null) limits = adjust.apply(limits);
        int limit = capture != null ? capture : old == null ? 0 : old.limit;
        Mode enabled = next.values().stream().filter(value -> value != Mode.OFF).findFirst().orElse(Mode.OFF);
        var runtime = start(server, enabled, limit, limits);
        if (runtime != null) runtime.modes.putAll(next);
    }

    String status() {
        var budget = lane.status();
        if (MachineEngine.INSTALLED) return "Engine on • workers=" + workers + " jobs=" + budget.jobLimit()
                + " queued/running/held=" + budget.queue() + "/" + budget.running() + "/" + budget.held()
                + " bytes=" + budget.bytes() + " capture=" + limit + " spans=" + spans.size() + " dropped=" + dropped
                + (trace == null ? "" : trace.status());
        return modes + " workers=" + workers + " jobs=" + budget.jobLimit() + " queued/running/held=" + budget.queue() + "/" + budget.running() + "/"
                + budget.held() + " bytes=" + budget.bytes() + " expired=" + budget.expired() + " declined=" + budget.declined()
                + " forecastHeld/yields=" + budget.forecastHeld() + "/" + budget.forecastYields()
                + " capture=" + spans.size() + "/" + limit + " dropped=" + dropped
                + " routes=" + routes.snapshot();
    }

    String inspect(String dimension, int chunkX, int chunkZ) {
        var found = new ArrayList<String>();
        if (trace != null) trace.inspect(dimension, chunkX, chunkZ, found);
        for (int index = spans.size() - 1; index >= 0 && found.size() < 6; index--) {
            Span span = spans.get(index);
            if (span.chunkX == chunkX && span.chunkZ == chunkZ && span.dimension.equals(dimension)) {
                found.add(span.tick + " " + span.site + " #" + span.lifetime + "/" + span.slot + " " + span.reason);
            }
        }
        return found.isEmpty() ? "No captured calls here. Use /chronos capture 8192 first." : String.join("\n", found);
    }
}
