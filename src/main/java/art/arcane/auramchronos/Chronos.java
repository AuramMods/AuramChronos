package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.Quiet;
import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.DistanceOrder.Input;
import art.arcane.auramchronos.api.DistanceOrder.Order;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.item.crafting.Recipe;
import java.util.function.IntConsumer;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;

@Mod.EventBusSubscriber(modid = AuramChronos.MOD_ID)
public final class Chronos {
    public enum Site {
        FURNACE, SMOKER, DETECTOR, HOPPER, ITEMS, LIVING, GROUND, POI, PICKUP, BOTTLES, FORAGE, EXPLORER, SURVEY,
        CAMPFIRE, STANDBY, DISPATCH, SLEEP, SHULKER, ROUTES, RANGE, PRODUCTION;
        boolean explicit() {
            return switch (this) {
                case FURNACE, SMOKER, DETECTOR, HOPPER, ITEMS, LIVING -> false;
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
    private final Map<Long, PredictionLane.Ticket<Input, Order>> pending = new HashMap<>();
    private long orderChecks, orderCheckNanos;
    private final Operations catalog = new Operations();
    private final BlockBindings blocks = new BlockBindings(catalog);
    private final MachineReads reads = new MachineReads(this, catalog);
    final IdleTickers idle = new IdleTickers(catalog);
    final TickOrder.Counts sleepCounts = new TickOrder.Counts();
    final TickOrder.RangeCounts rangeCounts = new TickOrder.RangeCounts();
    static final Set<Site> SLEEPERS = Set.of(Site.CAMPFIRE, Site.SHULKER, Site.DETECTOR);
    private Set<Site> sleepers = Set.of();

    public Set<Site> sleepSites() { return mode(Site.SLEEP) == Mode.APPLY ? sleepers : Set.of(); }

    static Set<Site> selectSleep(Set<Site> previous, Site family, Mode mode) {
        if (family == null) return mode == Mode.APPLY ? SLEEPERS : Set.of();
        if (!SLEEPERS.contains(family) || mode != Mode.APPLY && mode != Mode.OFF)
            throw new IllegalArgumentException("Expected apply/off sleep and a supported family");
        var selected = EnumSet.noneOf(Site.class);
        selected.addAll(previous);
        if (mode == Mode.APPLY) selected.add(family);
        else selected.remove(family);
        return Set.copyOf(selected);
    }

    public MachineReads reads() { return reads; }
    Mode mode(Site site) { return modes.get(site); }
    void disable(Site site) {
        modes.put(site, Mode.OFF);
        if (site == Site.CAMPFIRE || site == Site.SHULKER) modes.put(Site.SLEEP, Mode.OFF);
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
    private final EntityModels entities;
    private final Operations.Bound<SensorBinding.View, Input, Order> items, living;
    private final String session = UUID.randomUUID().toString();
    private final Map<Long, Subject> subjects = new HashMap<>();
    private final EnumMap<Site, Stats> stats = new EnumMap<>(Site.class);
    private final EnumMap<Site, Mode> modes = new EnumMap<>(Site.class);
    private final ArrayList<Span> spans = new ArrayList<>();
    private final ArrayList<TickOrder.Park> parks = new ArrayList<>();
    private final int limit;
    final EngineTrace trace;
    private long dropped;
    private int lifetime;

    private NavigationCensus navigation;
    private PoiColumns poi;
    private ForageOrders forage, perception;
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

    static boolean indexingPoi() {
        var runtime = OWNER.get();
        if (runtime == null) return false;
        Mode mode = runtime.modes.get(Site.POI);
        return mode == Mode.SHADOW || mode == Mode.APPLY;
    }

    PoiColumns poi() {
        if (poi == null) poi = new PoiColumns(this, server.overworld(), modes.get(Site.POI));
        return poi;
    }

    private GroundEngine ground;
    private RouteTrials routes;
    private boolean memo, burst;

    public RouteTrials routes() {
        if (routes == null) routes = new RouteTrials(this, lane);
        return routes;
    }

    Mode groundMode() { return modes.get(Site.GROUND); }

    static boolean groundTables(boolean memo, boolean burst, int workers, Mode routes) {
        return memo || burst && workers > 0 && routes != Mode.SHADOW;
    }

    GroundEngine ground() {
        if (ground == null) ground = new GroundEngine(this, entities == null ? GroundBinding.register(catalog) : entities.ground,
                lane, limit, !groundTables(memo, burst, workers, mode(Site.ROUTES)),
                groundMode() == Mode.SHADOW, burst);
        return ground;
    }

    void disableGround() {
        modes.put(Site.GROUND, Mode.OFF);
        if (ground != null) ground.invalidate(null, server.getTickCount());
    }

    @SubscribeEvent public static void unload(ChunkEvent.Unload event) {
        var runtime = OWNER.get();
        if (runtime == null || !(event.getLevel() instanceof ServerLevel world)
                || runtime.server != world.getServer() || world.dimension() != Level.OVERWORLD) return;
        if (runtime.routes != null) runtime.routes.clear();
        if (runtime.ground == null) return;
        var pos = event.getChunk().getPos();
        runtime.ground.invalidate(new PredictionLane.Area(world.dimension().location().toString(), pos.x, pos.z), runtime.server.getTickCount());
    }

    @SubscribeEvent public static void reload(TagsUpdatedEvent event) {
        if (MachineEngine.INSTALLED && event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) {
            var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) MachineEngine.reload(server);
        }
        var runtime = OWNER.get();
        if (runtime == null || event.getUpdateCause() != TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) return;
        if (runtime.ground != null) runtime.ground.invalidate(null, runtime.server.getTickCount());
        if (runtime.forage != null) runtime.forage.clear();
        if (runtime.perception != null) runtime.perception.clear();
        if (runtime.routes != null) runtime.routes.clear();
    }

    public NavigationCensus navigation() {
        if (navigation == null) navigation = new NavigationCensus(this);
        return navigation;
    }

    public void terrainEdit(Level level, BlockPos pos) {
        if (ground != null && level.dimension() == Level.OVERWORLD) {
            ground.edit(new PredictionLane.Area(level.dimension().location().toString(), pos.getX() >> 4, pos.getZ() >> 4),
                    pos.getY(), server.getTickCount());
        } else if (navigation != null && groundMode() == Mode.OBSERVE) navigation.edit(level, pos);
    }

    private Chronos(MinecraftServer server, Mode mode, int limit, PredictionLane.Limits limits) {
        this.server = server;
        entities = MachineEngine.INSTALLED ? MachineEngine.entities(server) : null;
        items = entities == null ? SensorBinding.register(catalog, true) : entities.items;
        living = entities == null ? SensorBinding.register(catalog, false) : entities.living;
        this.lane = new PredictionLane(limits, limit);
        production = new MachineBatches(lane);
        workers = limits.workers();
        this.limit = Math.min(65536, Math.max(0, limit));
        trace = entities != null && this.limit > 0 ? new EngineTrace(server, this.limit) : null;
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
        int count = Integer.getInteger("auramchronos.workers", Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        if (settings == null) settings = new Settings(PredictionLane.Limits.defaults(Math.max(0, Math.min(32, count))),
                Integer.getInteger("auramchronos.capture", 0));
        var runtime = start(server, Mode.APPLY, settings.capture(), settings.limits());
        runtime.modes.replaceAll((site, prior) -> switch (site) {
            case PRODUCTION, LIVING, FORAGE, GROUND -> Mode.APPLY;
            default -> Mode.OFF;
        });
        runtime.burst = true;
        return settings;
    }

    public static Chronos start(MinecraftServer server, Mode mode, int limit, PredictionLane.Limits limits) {
        if (!server.isSameThread()) throw new IllegalStateException("Not server owner");
        var old = OWNER.get();
        if (old != null) {
            if (old.poi != null) old.poi.close();
            if (old.forage != null) old.forage.clear();
            if (old.perception != null) old.perception.clear();
            if (old.routes != null) old.routes.clear();
            old.lane.close();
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
        var operation = runtime.entities == null ? null : runtime.entities.operation(site);
        return operation == null || MachineEngine.active(runtime.server, operation) ? runtime : null;
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent event) {
        if (MachineEngine.INSTALLED) MachineEngine.enable(event.getServer().overworld(), false);
        var runtime = OWNER.get();
        if (runtime != null && runtime.server == event.getServer()) start(runtime.server, Mode.OFF, 0);
    }

    @SubscribeEvent
    public static void dispatch(TickEvent.ServerTickEvent event) {
        var runtime = OWNER.get();
        if (runtime == null || runtime.server != event.getServer() || event.phase != TickEvent.Phase.END) return;
        int now = runtime.server.getTickCount();
        if (runtime.ground != null) runtime.ground.expire(now);
        runtime.pending.values().removeIf(job -> job.deadline() < now);
        runtime.lane.expire(now);
        if (MachineEngine.INSTALLED) runtime.production.prepare(now);
        else runtime.forecasts.prepare(runtime.lane, now);
        if (runtime.forage != null) runtime.forage.prepare(now);
        if (runtime.perception != null) runtime.perception.prepare(now);
        if (runtime.routes != null) runtime.routes.prepare(now);
        runtime.lane.dispatch();
    }

    public boolean recording() { return spans.size() < limit; }
    int workers() { return workers; }

    void entityCounts(Map<String, Long> counts) {
        for (var site : List.of(Site.FORAGE, Site.LIVING)) {
            String prefix = site.name().toLowerCase(java.util.Locale.ROOT) + ".";
            stats.get(site).outcomes.forEach((reason, total) -> counts.put(prefix + reason, total));
        }
        if (ground != null) counts.put("terrain.accepted", ground.consumed());
    }
    boolean capturing() { return limit > 0; }

    void recordPark(Level level, BlockPos pos, Object machine, TickOrder.Wake wake, long start, String operation, String state) {
        long end = System.nanoTime();
        if (recording()) parks.add(wake.trace(spans.size()));
        record(level, pos, machine, Site.SLEEP, start, end, 1, operation, state, "parked");
    }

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
        double distance = Double.POSITIVE_INFINITY;
        for (var player : level.players()) distance = Math.min(distance, player.distanceToSqr(pos.getCenter()));
        return Math.sqrt(distance);
    }

    public void export(Path file) throws IOException {
        write(file, snapshot());
    }

    public Map<String, Long> sleepTotals() {
        return sleepCounts.snapshot();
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
                "lane", lane.status(), "modes", Map.copyOf(modes), "forecasts", forecasts.status(),
                "orderValidation", Map.of("calls", orderChecks, "nanos", orderCheckNanos),
                "ground", navigation == null ? Map.of() : navigation.snapshot(),
                "terrain", ground == null ? Map.of() : ground.snapshot()));
        if (poi != null) result.put("poi", poi.snapshot());
        if (MachineEngine.INSTALLED) result.put("production", production.counts());
        if (trace != null) result.put("engine", trace.snapshot(MachineEngine.catalog(server)));
        if (forage != null) result.put("forage", forage.snapshot());
        if (perception != null) result.put("perception", perception.snapshot());
        if (capturing()) result.put("admissions", lane.admissions());
        if (routes != null) result.put("routes", routes.snapshot());
        if (mode(Site.RANGE) != Mode.OFF) result.put("range", rangeCounts.snapshot());
        if (mode(Site.SLEEP) != Mode.OFF) {
            result.put("sleep", sleepTotals());
            result.put("sleepSites", sleepSites());
            if (capturing()) result.put("sleepActivity", parks.stream().map(TickOrder.Park::snapshot).toList());
        }
        return result;
    }

    static Chronos owner(MinecraftServer server) {
        var current = OWNER.get();
        return current != null && current.server == server ? current : null;
    }

    static void configure(MinecraftServer server, Site target, Mode mode, UnaryOperator<PredictionLane.Limits> adjust, Integer capture) {
        configure(server, target, mode, adjust, capture, null);
    }

    static void configure(MinecraftServer server, Site target, Mode mode, UnaryOperator<PredictionLane.Limits> adjust,
                          Integer capture, Site family) {
        var old = owner(server);
        if (old != null && MachineEngine.INSTALLED) MachineEngine.settleAll(server);
        Set<Site> selected = old == null ? Set.of() : old.sleepSites();
        if (target == Site.SLEEP) {
            selected = selectSleep(selected, family, mode);
            if (family != null) mode = selected.isEmpty() ? Mode.OFF : Mode.APPLY;
        }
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
        if (runtime != null) {
            runtime.modes.putAll(next);
            runtime.sleepers = selected;
            runtime.memo = old != null && old.memo;
            runtime.burst = old != null && old.burst;
        }
    }

    static void memo(MinecraftServer server, boolean enabled) {
        configure(server, null, null, null, null);
        var runtime = owner(server);
        if (runtime != null) runtime.memo = enabled;
    }

    static void burst(MinecraftServer server, boolean enabled) {
        configure(server, null, null, null, null);
        var runtime = owner(server);
        if (runtime != null) runtime.burst = enabled;
    }

    String status() {
        var budget = lane.status();
        if (entities != null) return "Engine on • workers=" + workers + " jobs=" + budget.jobLimit()
                + " queued/running/held=" + budget.queue() + "/" + budget.running() + "/" + budget.held()
                + " bytes=" + budget.bytes() + " capture=" + limit + " spans=" + spans.size() + " dropped=" + dropped
                + (trace == null ? "" : trace.status());
        var item = stats.get(mode(Site.FORAGE) == Mode.OFF ? Site.ITEMS : Site.FORAGE);
        return modes + " workers=" + workers + " jobs=" + budget.jobLimit() + " queued/running/held=" + budget.queue() + "/" + budget.running() + "/"
                + budget.held() + " bytes=" + budget.bytes() + " expired=" + budget.expired() + " declined=" + budget.declined()
                + " forecastHeld/yields=" + budget.forecastHeld() + "/" + budget.forecastYields()
                + " capture=" + spans.size() + "/" + limit + " dropped=" + dropped + " item orders=" + item.outcomes
                + (navigation == null ? "" : " ground=" + stats.get(Site.GROUND).outcomes)
                + (poi == null ? "" : " poi=" + poi.snapshot())
                + (routes == null ? "" : " routes=" + stats.get(Site.ROUTES).outcomes)
                + (mode(Site.SLEEP) == Mode.OFF ? "" : " sleepSites=" + sleepSites() + " sleep=" + sleepTotals())
                + (mode(Site.RANGE) == Mode.OFF ? "" : " range=" + rangeCounts.snapshot())
                + " memo=" + memo + " burst=" + burst + (ground == null ? "" : " terrain=" + ground.status());
    }

    String inspect(String dimension, int chunkX, int chunkZ) {
        var found = new ArrayList<String>();
        if (trace != null) trace.inspect(dimension, chunkX, chunkZ, found);
        if (ground != null) {
            String detail = ground.inspect(dimension, chunkX, chunkZ);
            if (detail != null) found.add(detail);
        }
        for (int index = spans.size() - 1; index >= 0 && found.size() < 6; index--) {
            Span span = spans.get(index);
            if (span.chunkX == chunkX && span.chunkZ == chunkZ && span.dimension.equals(dimension)) {
                found.add(span.tick + " " + span.site + " #" + span.lifetime + "/" + span.slot + " " + span.reason);
            }
        }
        return found.isEmpty() ? "No captured calls here. Use /chronos capture 8192 first." : String.join("\n", found);
    }

    private static String order(List<? extends Entity> candidates) {
        long hash = 1;
        for (var candidate : candidates) hash = 31 * hash + candidate.getId();
        return Long.toHexString(hash);
    }

    public void sort(Site site, Villager observer, List<Entity> candidates,
                     Comparator<Entity> comparator, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> nativeSort) {
        String before = recording() ? order(candidates) : null;
        long start = System.nanoTime();
        var entry = site == Site.LIVING ? living : items;
        String reason = "native";
        PredictionLane.Timing timing = null;
        if ((site == Site.FORAGE || site == Site.LIVING && entities != null) && mode(site) != Mode.OBSERVE
                && (entities != null || catalog.active(entry))) {
            var orders = site == Site.LIVING ? perception : forage;
            if (orders == null) {
                orders = new ForageOrders(lane, entry, site, mode(site) == Mode.SHADOW);
                if (site == Site.LIVING) perception = orders;
                else forage = orders;
            }
            var outcome = orders.sort(new SensorBinding.View(observer, candidates, comparator), server.getTickCount(), nativeSort);
            reason = outcome.reason();
            timing = outcome.timing();
            if (trace != null) trace.result(entry.key(), outcome.applied());
            if (!outcome.applied()) nativeSort.call(candidates, comparator);
            if (reason.equals("mismatch")) {
                disable(site);
                orders.clear();
            }
        } else if (modes.get(site) == Mode.APPLY && site == Site.ITEMS && catalog.active(entry)) {
            var view = new SensorBinding.View(observer, candidates, comparator);
            var outcome = predict(view);
            reason = outcome.reason;
            timing = outcome.timing;
            if (!outcome.applied) nativeSort.call(candidates, comparator);
        } else if (modes.get(site) == Mode.SHADOW && catalog.active(entry) && candidates.size() <= 2048) {
            var view = new SensorBinding.View(observer, candidates, comparator);
            reason = entry.inspect(view);
            if (reason == null) {
                var input = entry.binding().capture(view);
                var proposed = entry.compute(input);
                var copy = new ArrayList<>(candidates);
                nativeSort.call(candidates, comparator);
                reason = "matched";
                for (int rank = 0; rank < candidates.size(); rank++) {
                    if (candidates.get(rank) != copy.get(proposed.index(rank))) {
                        reason = "mismatch";
                        modes.put(site, Mode.OFF);
                        break;
                    }
                }
            } else nativeSort.call(candidates, comparator);
        } else nativeSort.call(candidates, comparator);
        long end = System.nanoTime();
        record(observer.level(), observer.blockPosition(), observer, site, start, end, candidates.size(),
                before, recording() ? order(candidates) : null, reason, timing);
    }

    private record Outcome(boolean applied, String reason, PredictionLane.Timing timing) {}

    private boolean validOrder(SensorBinding.View view, Input input, Order order) {
        long start = System.nanoTime();
        boolean valid = items.binding().valid(view, input, order);
        orderCheckNanos += System.nanoTime() - start;
        orderChecks++;
        return valid;
    }

    private Outcome predict(SensorBinding.View view) {
        var observer = view.observer();
        long key = SensorBinding.id(observer);
        int tick = server.getTickCount(), count = view.candidates().size();
        var previous = pending.remove(key);
        String rejection = count < 32 ? "small" : count > 2048 ? "large" : items.inspect(view);
        if (rejection != null) {
            if (previous != null) lane.retire(key, previous);
            return new Outcome(false, rejection, null);
        }
        var pos = observer.blockPosition();
        var area = new PredictionLane.Area(observer.level().dimension().location().toString(), pos.getX() >> 4, pos.getZ() >> 4);
        int bytes = 1024 + count * 96;
        var binding = items.binding();
        var kernel = items.family().behavior();
        var answer = previous == null ? null : previous.ready();
        var timing = answer == null || previous.cached() || workers == 0 ? null : answer.timing();
        String reason = previous == null ? "cold" : previous.deadline() != tick ? "unexpected-slot"
                : !area.equals(previous.priority().area()) ? "moved" : answer == null ? "late"
                : answer.failure() != null ? answer.failure()
                : !validOrder(view, previous.input(), answer.value()) ? "stale" : null;
        if (reason == null) {
            if (lane.retain(key, previous, tick + 20)) pending.put(key, previous);
            else lane.retire(key, previous);
            binding.apply(view, answer.value());
            return new Outcome(true, timing == null ? "cached" : "accepted", timing);
        }
        if (previous != null) lane.retire(key, previous);
        if (previous != null && (workers == 0 || !reason.equals("stale"))) return new Outcome(false, reason, timing);
        var priority = new PredictionLane.Priority(area, tick + 20, 0, distance(observer.level(), pos));
        var next = lane.offer(key, tick, priority, bytes, kernel, () -> binding.capture(view));
        if (next == null) return new Outcome(false, previous == null ? "budget" : reason, timing);
        if (workers == 0) {
            var current = next.ready();
            if (current.failure() != null || !validOrder(view, next.input(), current.value())) {
                lane.retire(key, next);
                return new Outcome(false, current.failure() == null ? "stale" : current.failure(), null);
            }
            lane.consume(key, next);
            pending.put(key, next);
            binding.apply(view, current.value());
            return new Outcome(true, "sync", null);
        }
        pending.put(key, next);
        return new Outcome(false, reason, timing);
    }
}
