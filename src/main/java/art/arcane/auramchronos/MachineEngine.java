package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Evolution;
import art.arcane.auramchronos.api.PredictionLane;
import art.arcane.auramchronos.api.Machines;
import art.arcane.auramchronos.api.Networks;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.RegisterMachines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Iterator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;

@Mod.EventBusSubscriber(modid = AuramChronos.MOD_ID)
public final class MachineEngine extends EventOrder<TickingBlockEntity> {
    // A normal launch prepares adapters for loaded chunks. Only an explicit false opts out of hooks.
    public static final boolean INSTALLED = Boolean.parseBoolean(System.getProperty("auramchronos.engine", "true"));
    private static final Map<MinecraftServer, Session> servers = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int FAILURE_LIMIT = 3;
    private static final PredictionLane.Source ARRIVALS = new PredictionLane.Source("ARRIVALS", PredictionLane.Purpose.LIVE);
    private final ServerLevel world;
    private final boolean sable = ModList.get().isLoaded("sable");
    private Session session;
    private double centerX, centerZ, diameter;
    private final Map<Long, Set<Interval.Handle>> blocks = new HashMap<>();
    private final Map<Long, Set<Interval.Handle>> columns = new HashMap<>();
    private long columnSubscriptions, columnWakes;
    private final AreaInputs areas = new AreaInputs();
    private final PlayerInputs players = new PlayerInputs();
    private final Inputs.Changes clearDay = new Inputs.Changes();
    private long skyChecks;
    private final Map<Operations.Key, Long> hosted = new HashMap<>();
    private final Map<Interval.Handle, Question> questions = new java.util.IdentityHashMap<>();

    /** One machine waiting for one answer. Feeding it does not end the wait. Removing, reloading or unloading it does. */
    private static final class Question {
        final Machines.Port<?, ?, ?> port;
        final Machines.Catalog catalog;
        final long lifetime;
        long revision;
        Object asked, action;
        PredictionLane.Request<?, ?> request;

        Question(Machines.Port<?, ?, ?> port, Machines.Catalog catalog, long lifetime) {
            this.port = port;
            this.catalog = catalog;
            this.lifetime = lifetime;
        }
    }

    public interface Order {
        List<TickingBlockEntity> auramchronos$order();
    }

    public interface Binding {
        BlockEntity auramchronos$subject();
    }

    public interface Access {
        Interval.Handle auramchronos$interval();
        void auramchronos$interval(Interval.Handle handle);
        long auramchronos$revision();
        long auramchronos$lifetime();
        void auramchronos$edited();
    }

    public interface Input {
        void auramchronos$watch(Interval.Handle handle);
    }

    private static final class Session {
        final Machines definitions = new Machines();
        MachineNetwork network = new MachineNetwork();
        final Set<String> disabled = new HashSet<>();
        final Map<Operations.Key, Integer> failures = new HashMap<>();
        final Map<String, PredictionLane.Source> sources = new HashMap<>();
        final boolean authored;
        Machines.Catalog catalog;
        boolean enabled;
        Chronos.Settings settings;
        long mode;

        boolean allows(Machines.Port<?, ?, ?> port) {
            return enabled && port != null && !disabled.contains(port.family().name())
                    && (failures.isEmpty() || failures.getOrDefault(port.key(), 0) < FAILURE_LIMIT);
        }

        PredictionLane.Source source(Machines.Port<?, ?, ?> port) {
            return sources.computeIfAbsent(port.family().name(), name -> new PredictionLane.Source(name, PredictionLane.Purpose.LIVE));
        }

        // A machine whose question cannot be answered off the server thread goes back to its own ticker.
        void failed(Machines.Port<?, ?, ?> port, String reason) {
            // An authored machine has no other ticker. It keeps asking, and the lane has already logged why.
            if (port.source() == Machines.Source.AUTHORED) return;
            if (failures.merge(port.key(), 1, Integer::sum) == FAILURE_LIMIT) com.mojang.logging.LogUtils.getLogger()
                    .error("Chronos returned {} to its own ticker: {}", port.key(), reason);
        }

        Session() {
            if (INSTALLED) VanillaMachines.register(definitions);
            if (INSTALLED && ModList.get().isLoaded("thermal_expansion")) Thermal.register(definitions);
            if (INSTALLED && ModList.get().isLoaded("farmersdelight")) Kitchen.register(definitions);
            if (INSTALLED && ModList.get().isLoaded("entangled")) Entangled.register(definitions);
            if (INSTALLED && ModList.get().isLoaded("ae2")) Quantum.register(definitions);
            MinecraftForge.EVENT_BUS.post(new RegisterMachines(definitions));
            catalog = definitions.resolve(1);
            authored = catalog.ports().values().stream().anyMatch(port -> port.source() == Machines.Source.AUTHORED);
            catalog.rejected().forEach((key, reason) -> com.mojang.logging.LogUtils.getLogger()
                    .warn("Chronos declined {}: {}", key, reason));
        }
    }

    private Session session() {
        if (session == null) session = servers.get(world.getServer());
        return session;
    }

    static Machines.Catalog catalog(MinecraftServer server) { return servers.get(server).catalog; }

    static EngineTrace trace(Level world) {
        if (world == null) return null;
        var runtime = Chronos.owner(world.getServer());
        return runtime == null ? null : runtime.trace;
    }

    /** Decisions that belong to players and mobs rather than to a block. They can be switched off by name while diagnosing. */
    private static final List<String> SERVICES = List.of("play", "route", "sight", Lookups.FAMILY, Freight.FAMILY, Spawning.FAMILY,
            Searches.NEAR, Searches.EVERYWHERE, Selectors.FAMILY);

    static boolean allows(MinecraftServer server, String service) {
        var session = servers.get(server);
        return session != null && session.enabled && !session.disabled.contains(service);
    }

    static Map<String, Boolean> families(MinecraftServer server) {
        var session = servers.get(server);
        var families = new java.util.TreeMap<String, Boolean>();
        if (session != null) for (var name : SERVICES) families.put(name, !session.disabled.contains(name));
        if (session != null) for (var patch : Patch.all()) families.put(patch.name, !session.disabled.contains(patch.name));
        if (session != null) session.catalog.ports().values().forEach(port -> {
            if (port.source() != Machines.Source.TOPOLOGY) {
                String name = port.family().name();
                families.put(name, !session.disabled.contains(name));
            }
        });
        return families;
    }

    static boolean family(MinecraftServer server, String name, boolean enabled) {
        var session = servers.get(server);
        if (session == null || !families(server).containsKey(name)) return false;
        if (session.disabled.contains(name) != enabled) return true;
        session.mode++;
        if (session.enabled) Chronos.configure(server, null, null, null, null);
        if (enabled) session.disabled.remove(name);
        else session.disabled.add(name);
        session.network.handoff();
        Patch.refresh(server);
        return true;
    }

    @SubscribeEvent public static void starting(ServerAboutToStartEvent event) {
        var session = new Session();
        servers.put(event.getServer(), session);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void started(ServerStartedEvent event) {
        if (!INSTALLED) return;
        var server = event.getServer();
        var preferences = ChronosPreferences.of(server);
        var session = servers.get(server);
        session.settings = new Chronos.Settings(PredictionLane.Limits.defaults(preferences.workers()),
                Integer.getInteger("auramchronos.capture", 0));
        if (preferences.enabled()) enable(server.overworld(), true);
    }

    static int workers(MinecraftServer server) {
        var runtime = Chronos.owner(server);
        return runtime == null ? servers.get(server).settings.limits().workers() : runtime.workers();
    }

    static void workers(MinecraftServer server, int count) {
        if (workers(server) == count) return;
        var session = servers.get(server);
        if (session.enabled) Chronos.configure(server, null, null, limits -> limits.withWorkers(count), null);
        else session.settings = new Chronos.Settings(session.settings.limits().withWorkers(count), session.settings.capture());
    }

    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        servers.remove(event.getServer());
        Patch.stopped(event.getServer());
    }

    private record Adapter<Live extends BlockEntity>(BlockEntityTicker<Live> original) implements BlockEntityTicker<Live> {
        @Override public void tick(Level level, BlockPos pos, BlockState state, Live machine) {
            original.tick(level, pos, state, machine);
        }
    }

    public static <Live extends BlockEntity> BlockEntityTicker<Live> adapt(BlockEntityTicker<Live> original) {
        return new Adapter<>(original);
    }

    public static <Live extends BlockEntity> BlockEntityTicker<Live> bind(Level level, Live entity, BlockEntityTicker<Live> original) {
        if (!(level instanceof ServerLevel serverLevel) || !INSTALLED && original != null) return original;
        var trace = trace(level);
        if (original != null && !(original instanceof Adapter<?>)) {
            if (trace != null) trace.bound(entity, BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).toString(), "host ticker");
            return original;
        }
        var session = servers.get(serverLevel.getServer());
        if (session == null || original == null && !session.authored) return original;
        var key = Machines.block(BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).toString());
        var port = session.catalog.ports().get(key);
        var source = original == null ? Machines.Source.AUTHORED : Machines.Source.ADAPTED;
        if (port == null || port.source() != source || port.fields().type() != entity.getClass()) {
            if (trace != null && original != null) trace.bound(entity, key.target(), "no exact adapter");
            return original;
        }
        if (trace != null) trace.bound(entity, key.target(), source.name());
        return (world, pos, state, target) -> {
            if (!session.enabled && original != null) {
                original.tick(world, pos, state, target);
                return;
            }
            var current = session.catalog.ports().get(key);
            if (current == null || current.source() != source || current.fields().type() != target.getClass()) {
                if (original != null) original.tick(world, pos, state, target);
                return;
            }
            var currentEngine = engine(world);
            if (currentEngine != null && currentEngine.transition(current, target, pos, state)) return;
            retire(target);
            if (original != null) original.tick(world, pos, state, target);
            else current.transition(target);
        };
    }

    public MachineEngine(ServerLevel world) {
        this.world = world;
    }

    private static MachineEngine engine(Level level) {
        return INSTALLED && level instanceof Order owner
                && owner.auramchronos$order() instanceof MachineEngine engine ? engine : null;
    }

    public static Map<String, Long> status(Level level) {
        var engine = engine(level);
        if (engine == null) return Map.of();
        var counts = new java.util.LinkedHashMap<>(engine.counts());
        counts.put("enabled", engine.session().enabled ? 1L : 0L);
        counts.put("generation", engine.session().catalog.generation());
        engine.session().network.counts(counts);
        engine.areas.counts(counts);
        engine.players.counts(counts);
        counts.put("sky.checks", engine.skyChecks);
        counts.put("sky.subscribers", (long) engine.clearDay.size());
        counts.put("columns.live", (long) engine.columns.size());
        counts.put("columns.subscriptions", engine.columnSubscriptions);
        counts.put("columns.wakes", engine.columnWakes);
        ChunkReadiness.of(engine.world.getChunkSource().chunkMap).counts(counts);
        var runtime = Chronos.owner(engine.world.getServer());
        if (runtime != null) {
            counts.put("workers", (long) runtime.workers());
            runtime.production.counts().forEach((key, count) -> counts.put("production." + key, count));
            runtime.routes().refusals().forEach((reason, count) -> counts.put("route.native." + reason, (long) count));
            Lookups.refusals().forEach((reason, count) -> counts.put("recipe.native." + reason, (long) count));
            var backlog = runtime.lane().backlog();
            counts.put("late.waiting", (long) backlog.waiting());
            counts.put("late.out", (long) backlog.out());
            counts.put("late.oldest", (long) backlog.oldest());
            backlog.costs().forEach((family, cost) -> {
                counts.put("late." + family + ".asked", cost.asked());
                counts.put("late." + family + ".landed", cost.landed());
                counts.put("late." + family + ".cancelled", cost.cancelled());
                counts.put("late." + family + ".laneNanos", cost.laneNanos());
                counts.put("late." + family + ".kernelNanos", cost.kernelNanos());
            });
        }
        engine.hosted.forEach((key, count) -> counts.merge("event." + key.operation(), count, Long::sum));
        return counts;
    }

    public static boolean dispatch(Level level, Operations.Key key, Object input) {
        var engine = engine(level);
        if (engine == null || !engine.world.getServer().isSameThread()) return false;
        var session = engine.session();
        if (session == null || !session.enabled) return false;
        var port = session.catalog.ports().get(key);
        if (!session.allows(port) || !(port.fields() instanceof Machines.Event<?, ?, ?>)) return false;
        var trace = trace(level);
        boolean applied = port.transition(input, trace == null ? null : trace::refused) != null;
        if (trace != null) trace.result(key, applied);
        if (!applied) return false;
        engine.hosted.merge(key, 1L, Long::sum);
        return true;
    }

    public static void enable(Level level, boolean enabled) {
        var engine = engine(level);
        if (engine != null) {
            if (engine.session().enabled == enabled) return;
            engine.session().mode++;
            engine.session().enabled = enabled;
            engine.world.getServer().getAllLevels().forEach(MachineEngine::settle);
            engine.session().network = new MachineNetwork();
            engine.session().settings = Chronos.engine(engine.world.getServer(), enabled, engine.session().settings);
            Patch.refresh(engine.world.getServer());
        }
    }

    static void settleAll(MinecraftServer server) {
        server.getAllLevels().forEach(MachineEngine::settle);
    }

    public static void reload(MinecraftServer server) {
        settleAll(server);
        Lookups.forget();
        if (ModList.get().isLoaded("mekanism")) Freight.forget();
        var session = servers.get(server);
        if (session != null) {
            session.network = new MachineNetwork();
            session.failures.clear();
            session.catalog = session.definitions.resolve(session.catalog.generation() + 1);
        }
    }

    private static void settle(Level level) {
        var engine = engine(level);
        if (engine != null) engine.reset();
    }

    private boolean eligible(long chunk) {
        if (!world.shouldTickBlocksAt(chunk) || !world.areEntitiesLoaded(chunk)) return false;
        LevelChunk loaded = world.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
        return loaded != null && loaded.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING);
    }

    @Override Attempt prepare(TickingBlockEntity entry, Interval.Handle handle, Evolution<?, ?> evolution,
                              int from, int through) {
        var runtime = Chronos.current(world, Chronos.Site.PRODUCTION);
        if (runtime == null || runtime.mode(Chronos.Site.PRODUCTION) != Chronos.Mode.APPLY
                || !runtime.production.parallel() || !(entry instanceof Binding slot)) return null;
        var target = slot.auramchronos$subject();
        if (!(target instanceof Access owner) || owner.auramchronos$interval() != handle) return null;
        long lifetime = owner.auramchronos$lifetime();
        long revision = owner.auramchronos$revision();
        var network = session.network;
        var group = network.group(target);
        if (group != null && group.rejection() != null) return null;
        var pos = target.getBlockPos();
        var area = Chronos.area(world, pos);
        return runtime.production.stage(area, world.getServer().getTickCount() + 1, group == null ? 0 : group.priority(),
                Chronos.distance(world, pos), evolution, from, through,
                () -> handle.pending() && session.enabled && slot.auramchronos$subject() == target && !target.isRemoved()
                        && owner.auramchronos$interval() == handle && owner.auramchronos$lifetime() == lifetime
                        && owner.auramchronos$revision() == revision && target.getLevel() == world
                        && session.network == network && network.current(target, group),
                (reason, timing) -> {
                    long instant = System.nanoTime();
                    runtime.record(world, pos, target, Chronos.Site.PRODUCTION, instant, instant, through - from,
                            runtime.recording() ? BuiltInRegistries.BLOCK.getKey(target.getBlockState().getBlock()).toString() : null,
                            runtime.recording() ? from + "→" + through : null, reason, timing);
                });
    }

    public List<TickingBlockEntity> tickers(List<TickingBlockEntity> tickers) {
        var current = session();
        return select(tickers, current != null && current.enabled);
    }

    public Iterator<TickingBlockEntity> begin() {
        if (!session().enabled) return iterator();
        skyChanged();
        var border = world.getWorldBorder();
        if (border.getStatus() != BorderStatus.STATIONARY || centerX != border.getCenterX()
                || centerZ != border.getCenterZ() || diameter != border.getSize()) {
            reset();
            centerX = border.getCenterX();
            centerZ = border.getCenterZ();
            diameter = border.getSize();
        }
        return dispatch(this::eligible, world.getGameTime());
    }

    private boolean transition(Machines.Port<?, ?, ?> port, BlockEntity entity, BlockPos pos, BlockState state) {
        if (!session.allows(port) || !(current() instanceof Binding wrapper)
                || wrapper.auramchronos$subject() != entity || entity.getLevel() != world || entity.isRemoved()
                || world.getWorldBorder().getStatus() != BorderStatus.STATIONARY || sable && Plots.contains(world, pos)) return false;
        var machine = (Access) entity;
        var generation = session.catalog;
        var mode = session.mode;
        var trace = trace(world);
        long start = trace == null ? 0 : System.nanoTime();
        Interval interval;
        var runtime = port.family().patient() ? Chronos.owner(world.getServer()) : null;
        if (runtime != null && runtime.workers() > 0) {
            String reason = port.reject(entity);
            if (reason != null) {
                if (trace != null) trace.refused(port.key(), reason);
                return port.source() == Machines.Source.AUTHORED;
            }
            interval = proceed(port, entity, machine, runtime);
            if (interval == null) {
                ask(port, entity, machine, pos, runtime);
                return true;
            }
        } else interval = port.transition(entity, trace == null ? null : trace::refused);
        var listener = trace == null ? null : trace.transition(entity, port, interval, session.network, start);
        if (interval == null) return port.source() == Machines.Source.AUTHORED;
        if (interval != Interval.Rest.NEXT_TURN && mode == session.mode && generation == session.catalog && !entity.isRemoved()
                && wrapper.auramchronos$subject() == entity && entity.getBlockState() == state) {
            var handle = schedule(ChunkPos.asLong(pos), interval);
            if (listener != null) listen(listener);
            machine.auramchronos$interval(handle);
            handle.onRelease(() -> {
                if (machine.auramchronos$interval() == handle) machine.auramchronos$interval(null);
            });
            port.subscribe(entity, handle);
        }
        return true;
    }

    private Interval proceed(Machines.Port<?, ?, ?> port, BlockEntity entity, Access machine, Chronos runtime) {
        var handle = machine.auramchronos$interval();
        var question = handle == null ? null : questions.get(handle);
        if (question == null || !collect(handle) || question.action == null || question.port != port
                || question.catalog != session.catalog || question.lifetime != machine.auramchronos$lifetime()
                || !port.holds(entity, question.asked, question.revision == machine.auramchronos$revision())) return port.step(entity);
        long start = System.nanoTime();
        try {
            return port.commit(entity, question.action);
        } finally {
            runtime.lane().applied(session.source(port), System.nanoTime() - start);
        }
    }

    private void ask(Machines.Port<?, ?, ?> port, BlockEntity entity, Access machine, BlockPos pos, Chronos runtime) {
        var handle = schedule(ChunkPos.asLong(pos), Interval.Rest.UNTIL_INPUT);
        var question = new Question(port, session.catalog, machine.auramchronos$lifetime());
        machine.auramchronos$interval(handle);
        questions.put(handle, question);
        handle.onRelease(() -> {
            questions.remove(handle);
            if (machine.auramchronos$interval() == handle) machine.auramchronos$interval(null);
            if (question.request != null) question.request.cancel();
        });
        var group = session.network.group(entity);
        var area = Chronos.area(world, pos);
        int tick = world.getServer().getTickCount();
        question.request = request(runtime.lane(), port, entity, machine, question, handle,
                new PredictionLane.Priority(area, tick, group == null ? 0 : group.priority(), Chronos.distance(world, pos), session.source(port)), tick);
    }

    private <State, Action> PredictionLane.Request<State, Action> request(PredictionLane lane, Machines.Port<?, State, Action> port,
            BlockEntity entity, Access machine, Question question, Interval.Handle handle, PredictionLane.Priority priority, int tick) {
        var owner = session;
        return lane.request(priority, tick, port.family().behavior(), () -> {
            question.revision = machine.auramchronos$revision();
            var state = port.read(entity);
            question.asked = state;
            return state;
        }, answer -> {
            if (answer.failure() == null) {
                if (!owner.failures.isEmpty()) owner.failures.remove(port.key());
                question.action = answer.value();
                answer(handle);
                return;
            }
            if (!answer.failure().equals("closed")) owner.failed(port, answer.failure());
            handle.invalidate();
        });
    }

    private static final class Plots {
        static boolean contains(Level world, BlockPos pos) {
            return dev.ryanhcode.sable.Sable.HELPER.isInPlotGrid(world, pos.getX() >> 4, pos.getZ() >> 4);
        }
    }

    public static void observe(Object target) {
        if (INSTALLED && target instanceof Access access) {
            var handle = access.auramchronos$interval();
            if (handle != null) handle.observe();
        }
    }

    public static MachineNetwork network(Level world) {
        return network(world, null);
    }

    static MachineNetwork network(Level world, Operations.Key service) {
        var engine = engine(world);
        if (engine == null || !engine.world.getServer().isSameThread()) return null;
        var session = engine.session();
        if (session == null || !session.enabled) return null;
        return service == null || session.allows(session.catalog.ports().get(service)) ? session.network : null;
    }

    public static MachineNetwork.Route route(BlockEntity face) {
        var network = network(face.getLevel());
        if (network == null) return new MachineNetwork.Route(List.of(), "inactive");
        return network.route(engine(face.getLevel()).session().catalog, face);
    }

    public static void refresh(BlockEntity owner) {
        var network = network(owner.getLevel());
        if (network == null) return;
        var block = BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock());
        var port = engine(owner.getLevel()).session().catalog.ports().get(Networks.serviceKey(block.toString()));
        if (port == null || port.source() != Machines.Source.TOPOLOGY || port.reject(owner) != null
                || !(port.fields() instanceof Networks.Shared<?> shared)) return;
        var binding = owner.isRemoved() ? null : shared.resolve(owner);
        if (binding == null || binding.controller() == null) network.detach(owner);
        else network.attach(owner, shared.provider(), binding);
    }

    public static void dirty(Object target) {
        if (INSTALLED && target instanceof Access access) {
            if (target instanceof BlockEntity owner && owner.getLevel() instanceof ServerLevel level
                    && level.getServer().isSameThread()) {
                var session = servers.get(level.getServer());
                if (session != null && session.enabled) session.network.changed(owner);
            }
            access.auramchronos$edited();
        }
    }

    public static void change(Object target) {
        if (INSTALLED && target instanceof Access access) {
            dirty(target);
            var handle = access.auramchronos$interval();
            if (handle == null || waiting(target, handle)) return;
            access.auramchronos$interval(null);
            handle.invalidate();
        }
    }

    private static boolean waiting(Object target, Interval.Handle handle) {
        var engine = target instanceof BlockEntity machine ? engine(machine.getLevel()) : null;
        return engine != null && !engine.questions.isEmpty() && engine.questions.containsKey(handle);
    }

    /** Ends a machine's interval and any question it asked, because this object is leaving or being replaced. */
    public static void retire(Object target) {
        if (INSTALLED && target instanceof Access access) {
            dirty(target);
            var handle = access.auramchronos$interval();
            if (handle == null) return;
            access.auramchronos$interval(null);
            handle.invalidate();
        }
    }

    public static void watch(ItemStack stack, Interval.Handle handle) {
        if (stack == ItemStack.EMPTY) return;
        ((Input) (Object) stack).auramchronos$watch(handle);
        if (stack.getTag() instanceof Input tag) tag.auramchronos$watch(handle);
    }

    public static NonNullList<ItemStack> inventory(Object owner, NonNullList<ItemStack> inventory) {
        return new NonNullList<>(inventory, ItemStack.EMPTY) {
            @Override public ItemStack set(int index, ItemStack stack) {
                change(owner);
                return super.set(index, stack);
            }
        };
    }

    public static void watchArea(Level world, net.minecraft.world.phys.AABB bounds, Class<?> kind, Interval.Handle handle) {
        var engine = engine(world);
        if (engine == null) handle.invalidate();
        else engine.areas.watch(bounds, kind, handle);
    }

    static void prepareAreas(MinecraftServer server, PredictionLane lane, int now) {
        if (lane.limits().workers() == 0) return;
        for (var world : server.getAllLevels()) {
            var engine = engine(world);
            if (engine == null) continue;
            java.util.function.LongFunction<PredictionLane.Priority> rank = section -> {
                var area = new PredictionLane.Area(world.dimension().location().toString(), SectionPos.x(section), SectionPos.z(section));
                return new PredictionLane.Priority(area, now + 1, 0, Chronos.distance(world, SectionPos.of(section).center()), ARRIVALS);
            };
            var trace = trace(world);
            engine.areas.prepare(lane, now, rank, trace);
            engine.players.arrivals.prepare(lane, now, rank, trace);
        }
    }

    public static void entered(net.minecraft.world.entity.Entity entity) {
        if (!INSTALLED || !(entity.level() instanceof ServerLevel world) || !world.getServer().isSameThread()) return;
        var engine = engine(world);
        if (engine != null) engine.areas.entered(entity, entity.getBoundingBox());
    }

    public static void watch(Level world, BlockPos pos, Interval.Handle handle) {
        var engine = engine(world);
        if (engine == null) handle.invalidate();
        else subscribe(engine.blocks, pos.asLong(), handle);
    }

    public static void watchColumn(Level world, BlockPos pos, Interval.Handle handle) {
        var engine = engine(world);
        if (engine == null) handle.invalidate();
        else {
            engine.columnSubscriptions++;
            subscribe(engine.columns, ChunkPos.asLong(pos.getX(), pos.getZ()), handle);
        }
    }

    public static void watchChunk(ServerLevel world, long chunk, Interval.Handle handle) {
        ChunkReadiness.of(world.getChunkSource().chunkMap).watch(chunk, handle);
    }

    private static void subscribe(Map<Long, Set<Interval.Handle>> index, long key, Interval.Handle handle) {
        var listeners = index.computeIfAbsent(key, ignored -> new HashSet<>());
        if (listeners.add(handle)) handle.onRelease(() -> {
            listeners.remove(handle);
            if (listeners.isEmpty()) index.remove(key);
        });
    }

    public static void watchPlayers(ServerLevel world, Inputs.PlayerRange range, Interval.Handle handle) {
        var engine = engine(world);
        if (engine == null) handle.invalidate();
        else engine.players.watch(world, range, handle);
    }

    public static void playerChanged(net.minecraft.server.level.ServerPlayer player, boolean leaving) {
        if (!INSTALLED || !(player.level() instanceof ServerLevel world) || !world.getServer().isSameThread()) return;
        var engine = engine(world);
        if (engine != null) engine.players.changed(player, leaving);
    }

    public static void watchClearDay(Level world, Interval.Handle handle) {
        var engine = engine(world);
        if (engine == null || !world.isNight() && !world.isRaining()) handle.invalidate();
        else engine.clearDay.watch(handle);
    }

    public void skyChanged() {
        if (clearDay.size() == 0) return;
        skyChecks++;
        if (!world.isNight() && !world.isRaining()) clearDay.publish();
    }

    public static void edited(Level world, BlockPos pos) {
        var engine = engine(world);
        if (engine == null) return;
        if (!engine.columns.isEmpty()) {
            var column = engine.columns.get(ChunkPos.asLong(pos.getX(), pos.getZ()));
            if (column != null) {
                engine.columnWakes += column.size();
                List.copyOf(column).forEach(Interval.Handle::invalidate);
            }
        }
        if (engine.blocks.isEmpty()) return;
        var listeners = engine.blocks.get(pos.asLong());
        if (listeners != null) List.copyOf(listeners).forEach(Interval.Handle::invalidate);
    }

    public static ContainerData data(Object target, ContainerData delegate) {
        return new ContainerData() {
            @Override public int get(int index) {
                observe(target);
                return delegate.get(index);
            }

            @Override public void set(int index, int value) {
                change(target);
                delegate.set(index, value);
            }

            @Override public int getCount() { return delegate.getCount(); }
        };
    }
}
