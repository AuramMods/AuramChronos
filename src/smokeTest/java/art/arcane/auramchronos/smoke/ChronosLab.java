package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.api.PredictionLane;
import com.google.gson.Gson;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.NearestItemSensor;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.animal.Cow;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

@Mod.EventBusSubscriber(modid = "auramchronos_smoke")
public final class ChronosLab {
    private static final TicketType<Integer> BASE = TicketType.create("chronos_lab", Integer::compareTo);
    private static ChronosLab lab;
    private static EngineReplay engine;
    private static EngineLifecycle lifecycle;
    public static EngineReplay engine() { return engine; }
    static ChronosWorkshop workshop() { return lab == null ? null : lab.workshop; }
    static boolean sleepWindow() {
        return lab != null && lab.step >= lab.warmup && lab.phase < lab.modes.length && !lab.modes[lab.phase].equals("off");
    }
    public static HeldMapProbe heldMap() { return lab == null ? null : lab.heldMap; }
    record Visit(int phase, String mode, int elapsed, BlockPos address) {}
    static volatile Visit visit;
    private final BoxMenuReplay boxMenu = BoxMenuReplay.ENABLED ? new BoxMenuReplay() : null;
    static BoxMenuReplay boxMenu() { return lab == null ? null : lab.boxMenu; }
    private final int areas = Integer.getInteger("lab.areas", 3);
    private final int drops = Integer.getInteger("lab.drops", 160);
    private final int machines = Integer.getInteger("lab.machines", 16);
    private final int ticks = Integer.getInteger("lab.ticks", 240);
    private final int warmup = Integer.getInteger("lab.warmup", 80);
    private final int calls = Integer.getInteger("lab.sensorCalls", 1);
    private final int mixedInterval = Integer.getInteger("lab.mixedInterval", 0);
    private final int mapInterval = Integer.getInteger("lab.mapInterval", 0);
    private final List<ExplorerProbe> previews = new ArrayList<>();
    private final String[] modes = System.getProperty("lab.modes", "off,observe").split(",");
    private final java.util.BitSet stageWindows = new java.util.BitSet();
    private EnumMap<Stage, StageCost> stages;
    private Stage currentStage;
    private final HeldMapProbe heldMap = HeldMapProbe.create(modes.length, mapInterval);
    private final List<Base> bases = new ArrayList<>();
    private final List<ChronosVillage> villages = new ArrayList<>();
    private final ChronosWorkshop workshop = BarrelScan.ENABLED || Integer.getInteger("lab.workshop", 0) > 0
            ? new ChronosWorkshop(modes.length) : null;
    private WorkshopSwitchback switchback;
    private final GroundRoutes groundRoutes = Boolean.getBoolean("lab.routes") ? new GroundRoutes() : null;
    private final List<String> states = new ArrayList<>();
    private final List<Sample> samples = new ArrayList<>();
    private final ChronosNavigation navigation = Boolean.getBoolean("lab.navigation") ? new ChronosNavigation() : null;
    private final List<ChronosNavigation.Sample> routes = new ArrayList<>();
    private int step = -40, phase;
    private BlockPos observationStand;
    private Chronos runtime;
    private CadenceReplay cadence;
    private final RangeReplay range = RangeReplay.create(modes.length);
    private final PulseReplay pulses = PulseReplay.create();
    public static PulseReplay pulses() { return lab == null ? null : lab.pulses; }
    private final FlowReplay flow = FlowReplay.create(warmup, ticks);
    public static FlowReplay flow() { return lab == null ? null : lab.flow; }
    public static RangeReplay range() { return lab == null ? null : lab.range; }

    static void detectorVisit(net.minecraft.world.level.block.entity.BlockEntity machine) {
        if (lab != null && lab.cadence != null) lab.cadence.visit(machine);
    }

    public static void detectorUpdate(ServerLevel world, BlockPos pos) {
        if (lab != null && lab.cadence != null) lab.cadence.update(world, pos);
    }
    private CompletableFuture<Void> reload;
    private final com.sun.management.OperatingSystemMXBean process = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private final com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private long start, owner, cpu, bytes, gc, priorStart, priorCpu, wallNanos, intervalCpu, priorOwner, intervalOwner;

    private record Sample(int step, int serverTick, boolean generation, boolean travel, long nanos, long ownerCpu, long processCpu, long ownerBytes, long gcMillis,
                          long usedHeap, long wallNanos, long intervalCpu, long interactionNanos,
                          long vanillaTickNanos, long sensorNanos, long sensorCpu, long intervalOwner, boolean closing,
                          int nearbyPlayers, EnumMap<Stage, StageCost> stages) {}
    public enum Stage { CHUNKS, ENTITIES, MACHINES, VILLAGER_BRAINS }
    private static final class StageCost {
        long calls, nanos, cpu;
    }

    private ChronosLab() {
        String windows = System.getProperty("lab.stageWindows");
        if (windows == null) return;
        for (String value : windows.split(",", -1)) {
            int index = Integer.parseInt(value);
            if (index < 0 || index >= modes.length) throw new IllegalArgumentException("Unknown stage window " + index);
            stageWindows.set(index);
        }
    }

    public static void measure(ServerLevel world, Stage stage, Operation<Void> action, Object... arguments) {
        var active = lab;
        if (active == null || active.stages == null || !world.getServer().isSameThread()
                || active.currentStage != (stage == Stage.VILLAGER_BRAINS ? Stage.ENTITIES : null)) {
            action.call(arguments);
            return;
        }
        var cost = active.stages.computeIfAbsent(stage, ignored -> new StageCost());
        var parent = active.currentStage;
        active.currentStage = stage;
        long cpu = active.threads.getCurrentThreadCpuTime();
        long start = System.nanoTime();
        try {
            action.call(arguments);
        } finally {
            cost.nanos += System.nanoTime() - start;
            cost.cpu += active.threads.getCurrentThreadCpuTime() - cpu;
            cost.calls++;
            active.currentStage = parent;
        }
    }
    private long interaction, sensorNanos, sensorCpu;
    private boolean generation, travel;
    private final java.util.Set<Villager> observed = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private final List<Requests> demand = new ArrayList<>();
    private SearchDemand searchDemand;
    static void gateEdit() { if (lab.searchDemand != null) lab.searchDemand.edit(); }
    private Requests observer;

    public static final class Requests {
        private int calls, reached, partial, missing;
        private int poiQueries, poiResults;
        private long poiCpu;
        private long nanos, longest, cpu;
        private transient int depth;

        public long clock() { return lab.threads.getCurrentThreadCpuTime(); }
        public SearchDemand searchDemand() { return lab.searchDemand; }
        public boolean enter() { return depth++ == 0; }
        public void leave() { depth--; }

        public void collected(int records, long used) {
            poiQueries++;
            poiResults += records;
            poiCpu += used;
        }

        public void complete(net.minecraft.world.level.pathfinder.Path path, long elapsed, long used) {
            calls++;
            nanos += elapsed;
            longest = Math.max(longest, elapsed);
            cpu += used;
            if (path == null) missing++;
            else if (path.canReach()) reached++;
            else partial++;
        }
    }

    public static Requests observer(net.minecraft.world.entity.Mob mob) {
        var active = lab;
        return active != null && mob instanceof Villager && mob.getServer() != null && mob.getServer().isSameThread()
                && active.observed.contains(mob) ? active.observer : null;
    }
    private long sensorCalls, combats, journeys;
    private boolean reopened;
    private record Probe(Villager villager, NearestItemSensor items, NearestLivingEntitySensor<Villager> living) {}
    private record Base(BlockPos pos, List<Probe> villagers, List<ItemEntity> carrots) {}

    @SubscribeEvent
    public static void started(ServerStartedEvent event) throws IOException {
        if (!"chronos".equals(System.getProperty("auram.smoke"))) return;
        var mods = net.minecraftforge.fml.ModList.get().getMods();
        var artifacts = new java.util.LinkedHashMap<String, Object>();
        artifacts.put("loaded", mods.size());
        var expectedMods = Boolean.getBoolean("lab.standalone") ? List.of("auramchronos", "auramchronos_smoke")
                : List.of("auram", "auramchronos", "auramchronos_smoke");
        for (String id : expectedMods) {
            var matches = mods.stream().filter(mod -> mod.getModId().equals(id)).toList();
            if (matches.size() != 1) throw new AssertionError(id + " loaded " + matches.size() + " times");
            var info = matches.get(0);
            var file = info.getOwningFile().getFile().getFilePath();
            try {
                var digest = java.security.MessageDigest.getInstance("SHA-256");
                try (var stream = new java.security.DigestInputStream(Files.newInputStream(file), digest)) {
                    stream.transferTo(java.io.OutputStream.nullOutputStream());
                }
                artifacts.put(id, java.util.Map.of("version", info.getVersion().toString(), "sha256",
                        java.util.HexFormat.of().formatHex(digest.digest())));
            } catch (java.security.NoSuchAlgorithmException error) {
                throw new AssertionError(error);
            }
        }
        Files.writeString(Path.of("chronos-loaded.json"), new Gson().toJson(artifacts));
        if (System.getProperty("lab.verifyEngine") != null || Boolean.getBoolean("lab.engineSwitch")) {
            lifecycle = new EngineLifecycle(event.getServer().overworld());
            return;
        }
        if (Boolean.getBoolean("lab.engine")) {
            engine = new EngineReplay(event.getServer().overworld());
            return;
        }
        lab = new ChronosLab();
        ServerLevel world = event.getServer().overworld();
        if (!event.getServer().isDedicatedServer() && Files.exists(Path.of("chronos-reopen.txt"))) {
            lab.reopened = true;
            return;
        }
        if (System.getProperty("lab.verify") != null) {
            String expected = Files.readString(Path.of(System.getProperty("lab.verify")));
            String actual = checkpoint(world);
            for (var site : Chronos.Site.values()) {
                if (Chronos.current(world, site) != null) throw new AssertionError("Active after restart: " + site);
            }
            if (!expected.equals(actual)) {
                throw new AssertionError("Restart mismatch: " + expected + " vs " + actual);
            }
            String workshopFile = System.getProperty("lab.verifyWorkshop");
            String baseline = System.getProperty("lab.recordWorkshop");
            if (baseline != null && workshopFile != null) throw new IllegalArgumentException("Choose recordWorkshop or verifyWorkshop");
            String result = baseline != null ? " " + ChronosWorkshop.restart(world, Path.of(baseline), true)
                    : workshopFile == null ? "" : " " + ChronosWorkshop.restart(world, Path.of(workshopFile), false);
            Files.writeString(Path.of("chronos-pass.txt"), "Restarted off: " + actual + result);
            lab = null;
            event.getServer().halt(false);
            return;
        }
        for (int area = 0; area < lab.areas; area++) {
            int spacing = Integer.getInteger("lab.walkers", 0) > 0 ? Integer.getInteger("lab.spacing", 64) : 96;
            BlockPos pos = new BlockPos(328 + area * spacing, 80, 8);
            world.getChunkSource().addRegionTicket(BASE, new ChunkPos(pos), 3, area, true);
            lab.bases.add(new Base(pos, new ArrayList<>(), new ArrayList<>()));
        }
    }

    private static String checkpoint(ServerLevel world) {
        var machine = (AbstractFurnaceBlockEntity) world.getBlockEntity(new BlockPos(325, 75, 8));
        var state = machine.saveWithoutMetadata();
        return state.getShort("BurnTime") + ":" + state.getShort("CookTime") + ":" + state.getShort("CookTimeTotal")
                + ":" + state.get("Items") + ":" + state.get("RecipesUsed");
    }

    private void setup(ServerLevel world, Base base) {
        Random random = new Random(104729);
        BlockPos pos = base.pos;
        ChunkPos center = new ChunkPos(pos);
        for (int chunkX = center.x - 1; chunkX <= center.x + 1; chunkX++) {
            for (int chunkZ = center.z - 1; chunkZ <= center.z + 1; chunkZ++) world.getChunk(chunkX, chunkZ);
        }
        if (Integer.getInteger("lab.walkers", 0) > 0) villages.add(new ChronosVillage(world, pos));
        world.setBlockAndUpdate(pos.below(), Blocks.DAYLIGHT_DETECTOR.defaultBlockState());
        world.setBlockAndUpdate(pos.below().east(), Blocks.REDSTONE_LAMP.defaultBlockState());
        world.setBlockAndUpdate(pos.below().south(2), Blocks.HOPPER.defaultBlockState());
        world.setBlockAndUpdate(pos.below().south(3), Blocks.REDSTONE_BLOCK.defaultBlockState());
        world.setBlockAndUpdate(pos.below(2).west(), Blocks.FARMLAND.defaultBlockState());
        world.setBlockAndUpdate(pos.below().west(), Blocks.WHEAT.defaultBlockState());
        if (Boolean.getBoolean("lab.parity")) {
            world.setBlockAndUpdate(pos.above(25), Blocks.FARMLAND.defaultBlockState());
            world.setBlockAndUpdate(pos.above(26).east(), Blocks.GLOWSTONE.defaultBlockState());
        }
        for (int index = 0; index < Integer.getInteger("lab.villagers", 10); index++) {
            Villager villager = new Villager(EntityType.VILLAGER, world);
            villager.setNoAi(true);
            villager.setNoGravity(true);
            villager.setPos(pos.getX() + index % 5 * 2, 84, pos.getZ() + index / 5 * 2);
            if (!world.addFreshEntity(villager)) throw new AssertionError("Cannot spawn probe villager");
            base.villagers.add(new Probe(villager, new NearestItemSensor(), new NearestLivingEntitySensor<>()));
        }
        if (navigation != null) navigation.setup(world, base.villagers.get(0).villager.blockPosition());
        for (int index = 0; index < drops; index++) {
            boolean scatter = Boolean.getBoolean("lab.scatter");
            double east = random.nextDouble() * (scatter ? 34 : 26) - (scatter ? 17 : 13);
            double height = (scatter && index % 2 == 0 ? 103 : 87) + random.nextDouble() * 6;
            double south = random.nextDouble() * (scatter ? 42 : 26) - (scatter ? 21 : 13);
            var item = new ItemEntity(world, pos.getX() + east, height, pos.getZ() + south,
                    new ItemStack(Items.CARROT, 64), 0, 0, 0);
            item.setNoGravity(true);
            item.setNeverPickUp();
            item.setUnlimitedLifetime();
            if (!world.addFreshEntity(item)) throw new AssertionError("Cannot spawn probe carrot");
            base.carrots.add(item);
        }
    }

    private void reset(ServerLevel world, Base base) {
        for (int index = 0; index < machines; index++) {
            BlockPos address = base.pos.offset(index % 8 - 4, -5, index / 8);
            if (world.getBlockEntity(address) instanceof AbstractFurnaceBlockEntity previous) previous.clearContent();
            world.removeBlock(address, false);
            world.setBlockAndUpdate(address, (index % 3 == 1 ? Blocks.SMOKER : Blocks.FURNACE).defaultBlockState());
            var machine = (AbstractFurnaceBlockEntity) world.getBlockEntity(address);
            if (index % 3 != 2) {
                machine.setItem(0, new ItemStack(index % 3 == 1 ? Items.BEEF : Items.IRON_ORE, 17));
                machine.setItem(1, new ItemStack(Items.COAL, 26));
            }
        }
    }

    private void exercise(ServerLevel world, Base base) {
        if (Boolean.getBoolean("lab.disturb") && step >= warmup) disturb(world, base);
        if (step < 7 || step >= Math.min(27, warmup)) {
            long cpuStart = threads.getCurrentThreadCpuTime();
            long beforeSensors = System.nanoTime();
            for (Probe probe : base.villagers) {
                for (int call = 0; call < calls; call++) {
                    probe.items.tick(world, probe.villager);
                    probe.living.tick(world, probe.villager);
                    sensorCalls += 2;
                }
            }
            sensorNanos += System.nanoTime() - beforeSensors;
            sensorCpu += threads.getCurrentThreadCpuTime() - cpuStart;
        }
        if (step == warmup + 24) world.removeBlock(base.pos.below().south(3), false);
        if (step == warmup + 44) world.setBlockAndUpdate(base.pos.below().south(3), Blocks.REDSTONE_BLOCK.defaultBlockState());
        if ((step == warmup + 32 || step == warmup + 64) && !base.carrots.isEmpty()) {
            var item = base.carrots.get(0);
            item.setPos(item.getX() + (step == warmup + 32 ? 0.01 : -0.01), item.getY(), item.getZ());
        }
        if (step == warmup + 19 && machines > 0) {
            BlockPos address = base.pos.offset(-4, -5, 0);
            var machine = (AbstractFurnaceBlockEntity) world.getBlockEntity(address);
            for (int bonus = 0; bonus < 18; bonus++) {
                AbstractFurnaceBlockEntity.serverTick(world, address, machine.getBlockState(), machine);
            }
        }
    }

    private void disturb(ServerLevel world, Base base) {
        int elapsed = step - warmup;
        if (!base.carrots.isEmpty()) {
            int last = base.carrots.size() - 1;
            var previous = base.carrots.get(last);
            if (elapsed == 45) {
                previous.discard();
                var copy = new ItemEntity(world, previous.getX(), previous.getY(), previous.getZ(),
                        previous.getItem().copy(), 0, 0, 0);
                copy.setNoGravity(true);
                copy.setNeverPickUp();
                copy.setUnlimitedLifetime();
                if (!world.addFreshEntity(copy)) throw new AssertionError("Cannot replace carrot");
                base.carrots.set(last, copy);
            }
            if (elapsed == 80) previous.getItem().getOrCreateTag().putBoolean("fixture", true);
            if (elapsed == 101) previous.getItem().setTag(null);
        }
        if (!base.villagers.isEmpty() && (elapsed == 110 || elapsed == 136)) {
            var observer = base.villagers.get(base.villagers.size() - 1).villager;
            observer.setPos(observer.getX() + (elapsed == 110 ? 16 : -16), observer.getY(), observer.getZ());
        }
        var address = base.pos.above(10);
        if (elapsed == 0) world.setBlockAndUpdate(address, Blocks.DAYLIGHT_DETECTOR.defaultBlockState());
        if (elapsed >= 42) return;
        var detector = (DaylightDetectorBlockEntity) world.getBlockEntity(address);
        var state = detector.getBlockState();
        var ticker = state.getTicker(world, BlockEntityType.DAYLIGHT_DETECTOR);
        int prior = state.getValue(DaylightDetectorBlock.POWER);
        for (int repeat = 0; repeat < 2; repeat++) ticker.tick(world, address, detector.getBlockState(), detector);
        int power = detector.getBlockState().getValue(DaylightDetectorBlock.POWER);
        if (world.getGameTime() % 20 != 0 && power != prior) throw new AssertionError("Early detector change");
        if (elapsed == 41) world.removeBlock(address, false);
    }

    static ServerPlayer participant(MinecraftServer server) {
        var player = server.getPlayerList().getPlayers().get(0);
        if (player.level().dimension().location().toString().equals("auram:zero")) {
            try {
                var origins = Class.forName("art.arcane.auram.origin.OriginApi");
                var select = origins.getDeclaredMethod("select", ServerPlayer.class, ResourceLocation.class);
                select.setAccessible(true);
                select.invoke(null, player, origins.getField("KITCHEN_SINK").get(null));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not select the disposable origin", error);
            }
        }
        return player;
    }

    private void travel(MinecraftServer server) {
        int elapsed = step - warmup;
        if (elapsed < 0 || elapsed % 40 != 0 || server.getPlayerList().getPlayers().isEmpty()) return;
        var player = participant(server);
        boolean local = Boolean.getBoolean("lab.local");
        var furnace = bases.get(local ? 0 : elapsed / 200 % areas).pos.offset(-4, -5, 0);
        if (elapsed == 0 || !local && elapsed % 200 == 0) {
            travel = true;
            player.teleportTo(server.overworld(), furnace.getX() + .5, furnace.getY() + 1, furnace.getZ() + .5, 0, 90);
            if (player.level() != server.overworld()) throw new AssertionError("Player did not reach the base");
        } else if (!local && elapsed % 600 == 560) {
            travel = true;
            player.teleportTo(server.getLevel(Level.NETHER), 8.5, 129, 8.5, 0, 0);
        } else {
            visit = new Visit(phase, modes[phase], elapsed, furnace);
        }
    }

    private void mixed(MinecraftServer server) {
        var dimension = journeys % 2 == 0 ? Level.OVERWORLD : Level.NETHER;
        var world = server.getLevel(dimension);
        int chunk = 80 + (int) (journeys % 40) * 3;
        world.getChunk(chunk, 8);
        var attacker = new Zombie(world);
        var target = new Cow(EntityType.COW, world);
        target.setPos(chunk * 16 + 4, 100, 132);
        attacker.setPos(chunk * 16 + 5, 100, 132);
        if (world.addFreshEntity(target) && world.addFreshEntity(attacker) && attacker.doHurtTarget(target)) combats++;
        target.discard();
        attacker.discard();
        journeys++;
    }

    private void blockControls(ServerLevel world, BlockPos origin) {
        var lamp = origin.above(30);
        world.setBlockAndUpdate(lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
        world.setBlockAndUpdate(lamp.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        if (!world.getBlockState(lamp).getValue(RedstoneLampBlock.LIT)) throw new AssertionError("Unlit control");
        world.removeBlock(lamp.east(), false);
        var crop = origin.above(26).west(3);
        var roof = crop.above(2);
        world.setBlockAndUpdate(roof, Blocks.GLASS.defaultBlockState());
        world.setBlockAndUpdate(crop.below(), Blocks.FARMLAND.defaultBlockState());
        var random = RandomSource.create(104729);
        var growth = new StringBuilder("wheat,");
        int advances = 0;
        for (int attempt = 0; attempt < 100; attempt++) {
            world.setBlockAndUpdate(crop, Blocks.WHEAT.defaultBlockState());
            world.getBlockState(crop).randomTick(world, crop, random);
            var result = world.getBlockState(crop);
            if (!result.is(Blocks.WHEAT)) throw new AssertionError("Seedling replaced at " + attempt + ": " + result);
            int age = result.getValue(CropBlock.AGE);
            advances += age;
            growth.append(age);
        }
        if (advances == 0) throw new AssertionError("Wheat never grew");
        states.add(growth.append(',').append(random.nextLong()).toString());
        world.removeBlock(crop, false);
        world.removeBlock(roof, false);
    }

    private void observe(ServerLevel world, Base base) {
        StringBuilder row = new StringBuilder().append(step).append(',').append(base.pos.getX());
        if (base == bases.get(0)) {
            boolean lit = world.getBlockState(base.pos.above(30)).getValue(RedstoneLampBlock.LIT);
            if (step == warmup + 8 && lit) throw new AssertionError("Lamp missed scheduled tick");
            row.append(',').append(lit);
        }
        for (int index = 0; index < machines; index++) {
            var furnace = (AbstractFurnaceBlockEntity) world.getBlockEntity(base.pos.offset(index % 8 - 4, -5, index / 8));
            var data = furnace.saveWithoutMetadata();
            row.append(',').append(data.getShort("BurnTime")).append(':').append(data.getShort("CookTime"))
                    .append(':').append(furnace.getItem(0).getCount()).append(':').append(furnace.getItem(1).getCount())
                    .append(':').append(furnace.getItem(2).getCount());
        }
        for (Probe probe : base.villagers) {
            var brain = probe.villager.getBrain();
            row.append(',').append(brain.getMemory(MemoryModuleType.NEAREST_VISIBLE_WANTED_ITEM)
                    .map(base.carrots::indexOf).orElse(-1));
            brain.getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES).ifPresent(list -> {
                for (var entity : list) row.append(':').append(entity.blockPosition().asLong());
            });
        }
        states.add(row.toString());
    }

    private static long gcTime() {
        long total = 0;
        for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) total += collector.getCollectionTime();
        return total;
    }

    private int completed(ServerLevel world) {
        int output = 0;
        for (var base : bases) {
            for (var probe : base.villagers) {
                if (probe.villager.isRemoved()) throw new AssertionError("Lost villager at " + base.pos + ": " + probe.villager.getRemovalReason());
            }
            for (var item : base.carrots) {
                if (item.isRemoved()) throw new AssertionError("Lost drop at " + base.pos + ": " + item.getRemovalReason());
            }
            for (int index = 0; index < machines; index++) {
                var machine = (AbstractFurnaceBlockEntity) world.getBlockEntity(base.pos.offset(index % 8 - 4, -5, index / 8));
                output += machine.getItem(2).getCount();
            }
        }
        return output;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void levelTick(TickEvent.LevelTickEvent event) {
        if (engine != null && event.phase == TickEvent.Phase.START && event.level instanceof ServerLevel world)
            engine.levelTick(world);
    }

    @SubscribeEvent public static void stopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        engine = null;
        lifecycle = null;
        lab = null;
    }

    static void checkpointEngine(ServerLevel world) throws IOException {
        engine = null;
        lifecycle = new EngineLifecycle(world);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(TickEvent.ServerTickEvent event) throws IOException {
        if (engine != null && event.phase == TickEvent.Phase.START) engine.before(event.getServer().overworld());
        if (lab != null && event.phase == TickEvent.Phase.START) lab.begin(event.getServer());
    }

    private void begin(MinecraftServer server) throws IOException {
        var world = server.overworld();
        if (reopened) {
            for (var site : Chronos.Site.values()) {
                if (Chronos.current(world, site) != null) throw new AssertionError("Runtime survived disconnect");
            }
            return;
        }
        world.resetEmptyTime();
        if (step == -20 && range != null) range.load(world);
        if (step == -20 && pulses != null) pulses.load(world);
        if (step == -5 && pulses != null) pulses.install(world);
        if (step == -20 && flow != null) flow.load(world);
        if (step == -5 && flow != null) flow.install(world);
        if (step == -20) for (var base : bases) setup(world, base);
        if (step == -18 && Boolean.getBoolean("lab.poiReplay")) PoiReplay.run(world, bases.get(0).pos);
        if (step == -17 && Boolean.getBoolean("lab.groundReplay")) GroundReplay.run(world, bases.get(0).pos);
        if (groundRoutes != null && step >= -GroundRoutes.STEPS && step < 0) groundRoutes.tick(world, bases.get(0).pos, step + GroundRoutes.STEPS);
        if ((!villages.isEmpty() || workshop != null) && !server.isDedicatedServer() && step == -5) {
            var player = participant(server);
            int offset = boxMenu == null ? (bases.get(areas - 1).pos.getX() - bases.get(0).pos.getX()) / 2 : 6;
            BlockPos stand = bases.get(0).pos.offset(offset, 18, 0);
            world.setBlockAndUpdate(stand.below(), Blocks.STONE.defaultBlockState());
            if (Boolean.getBoolean("lab.stationary")) {
                observationStand = stand;
                for (var pos : BlockPos.betweenClosed(stand.offset(-1, 0, -1), stand.offset(1, 2, 1))) {
                    boolean inside = pos.equals(stand) || pos.equals(stand.above());
                    world.setBlockAndUpdate(pos.immutable(), (inside ? Blocks.AIR : Blocks.GLASS).defaultBlockState());
                }
            }
            if (boxMenu != null) boxMenu.install(world, stand.east());
            player.teleportTo(world, stand.getX() + .5, stand.getY(), stand.getZ() + .5, 0, 0);
            if (boxMenu != null) player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        }
        if (Boolean.getBoolean("lab.controls") && step == -18) {
            var source = server.createCommandSourceStack();
            if (server.getCommands().performPrefixedCommand(source.withPermission(0).withSuppressedOutput(), "chronos apply") != 0) {
                throw new AssertionError("Non-operator changed simulation");
            }
            commands(server, "observe", "apply items", "workers 2", "capture 2048");
        }
        if (Boolean.getBoolean("lab.controls") && step == -2) {
            commands(server, "status", "inspect 20 0", "export", "reset", "off items", "off");
            if (Chronos.current(world, Chronos.Site.ITEMS) != null) throw new AssertionError("Still active");
        }
        if (step > -18 && step < -2 && Boolean.getBoolean("lab.controls")) {
            for (var base : bases) exercise(world, base);
        }
        if (step < 0) return;
        if (DistanceDemand.FLIGHT && phase == 0 && step == 0) {
            var player = participant(server);
            player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(world, 328.5, 148, 8.5, -90, 0);
        }
        if (observationStand != null) {
            var player = server.getPlayerList().getPlayers().get(0);
            if (player.level() != world || !player.blockPosition().equals(observationStand))
                throw new AssertionError("Observer left " + observationStand + " at " + step + ": " + player.position());
        }
        if (step == 0 || step == warmup) {
            boolean stock = modes[phase].equals("stock");
            if (step == 0 && modes[phase].startsWith("switch")) {
                switchback = new WorkshopSwitchback(modes[phase], ticks, warmup);
            }
            if (!stock) Chronos.start(server, Chronos.Mode.OFF, 0);
            if (step == 0 && range != null) range.install(world, phase);
            for (var base : bases) reset(world, base);
            if (workshop != null && (step == 0 || !Boolean.getBoolean("lab.settled"))) {
                workshop.clear(phase);
                for (var base : bases) workshop.reset(world, base.pos);
            }
            if (workshop != null && step == warmup) workshop.startMeasurement();
            observed.clear();
            for (var village : villages) village.reset(world, observed);
            if (!stock && switchback == null) configure(server);
            if (step == warmup && Boolean.getBoolean("lab.machineReplay"))
                MachineReplay.run(world, bases.get(0).pos.above(22), states);
            if (step == warmup && Boolean.getBoolean("lab.idleReplay"))
                MachineReplay.campfires(world, bases.get(0).pos.above(22), states);
            if (step == warmup && ChronosWorkshop.DISPATCH && Boolean.getBoolean("lab.idleReplay"))
                MachineReplay.dispatch(world, bases.get(0).pos.above(23), states);
            if (step == warmup && Boolean.getBoolean("lab.orderReplay"))
                new OrderReplay(world, bases.get(0).pos.above(24), states);
            if (step == warmup && Boolean.getBoolean("lab.cadenceReplay")) {
                cadence = new CadenceReplay();
                for (var base : bases) cadence.install(world, base.pos.above(28));
            }
            if (step == warmup && Boolean.getBoolean("lab.parity")) {
                blockControls(world, bases.get(0).pos);
                CookingReplay.run(world, bases.get(0).pos.above(20), states);
            }
            if (step == warmup) sensorCalls = combats = journeys = 0;
            if (step == warmup && ChronosSaves.ENABLED) ChronosSaves.begin();
            if (step == warmup && DistanceDemand.FLIGHT) DistanceDemand.begin();
        }
        if (DistanceDemand.FLIGHT && step >= warmup) {
            var player = server.getPlayerList().getPlayers().get(0);
            if (player.level() != world) throw new AssertionError("Flight left the overworld");
            DistanceDemand.position(server.getTickCount(), player);
        }
        if (switchback != null && step >= warmup) switchback.select(server, step - warmup);
        if (step >= warmup && stageWindows.get(phase)) stages = new EnumMap<>(Stage.class);
        gc = gcTime();
        cpu = process.getProcessCpuTime();
        bytes = threads.getCurrentThreadAllocatedBytes();
        owner = threads.getCurrentThreadCpuTime();
        intervalOwner = owner - priorOwner;
        priorOwner = owner;
        start = System.nanoTime();
        wallNanos = start - priorStart;
        intervalCpu = cpu - priorCpu;
        priorStart = start;
        priorCpu = cpu;
        if (!observed.isEmpty() && step >= warmup) {
            observer = new Requests();
            if (step == warmup && Boolean.getBoolean("lab.searchDemand")) searchDemand = new SearchDemand();
            if (searchDemand != null) searchDemand.begin(server.getTickCount());
        }
        if (Boolean.getBoolean("lab.reload") && step == warmup + ticks / 2) {
            reload = server.reloadResources(server.getPackRepository().getSelectedIds());
        }
        travel = false;
        generation = mixedInterval > 0 && step >= warmup && (step - warmup) % mixedInterval == 0;
        if (generation) mixed(server);
        if (mapInterval > 0 && (step - warmup) % mapInterval == 0) {
            var preview = ExplorerProbe.render(world, threads, step - warmup, (step - warmup) / mapInterval);
            if (step >= warmup) previews.add(preview);
        }
        if (!server.isDedicatedServer() && Boolean.getBoolean("lab.interact")) travel(server);
        if (boxMenu != null && step >= warmup) boxMenu.change(server.getPlayerList().getPlayers().get(0), phase, modes[phase], step - warmup);
        if (heldMap != null && step == warmup) heldMap.equip(phase, participant(server), threads);
        sensorNanos = sensorCpu = 0;
        for (var base : bases) exercise(world, base);
        if (workshop != null) workshop.change(world, step - warmup);
        if (cadence != null) cadence.change(world, step - warmup);
        if (range != null && step >= warmup) range.change(world, step - warmup);
        if (pulses != null && step >= warmup) pulses.start(world);
        if (flow != null) flow.start(world, step);
        for (var village : villages) village.tick(world, step >= warmup ? step - warmup : step);
        if (searchDemand != null) searchDemand.start(observed);
        if (navigation != null && step % 5 == 0) {
            for (var base : bases) {
                var route = navigation.measure(threads, world, base.villagers.get(0).villager, step % 10 == 0);
                if (step >= warmup) routes.add(route);
            }
        }
        long probeStart = System.nanoTime();
        if (workshop != null) workshop.probe(world, step);
        if (machines > 0) {
            var machine = (AbstractFurnaceBlockEntity) world.getBlockEntity(bases.get(0).pos.offset(-4, -5, 0));
            machine.getItem(2).getCount();
        }
        interaction = System.nanoTime() - probeStart;
    }

    private void configure(MinecraftServer server) {
        String mode = modes[phase].replaceAll("[0-9]+$", "");
        int workers = mode.equals(modes[phase]) ? 0 : Integer.parseInt(modes[phase].substring(mode.length()));
        int capture = step == warmup ? Integer.getInteger("lab.capture", 32768) : 0;
        if (mode.equals("trace")) {
            mode = "observe";
            if (step == warmup) capture = 65536;
        }
        String site = System.getProperty("lab.site");
        if (site != null && !mode.equals("off")) {
            if (site.equals("forage") && mode.equals("legacy")) {
                commands(server, "apply items", "workers " + workers, "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.ITEMS);
                return;
            }
            if (ChronosWorkshop.COMBINED) WorkshopSwitchback.configureMachines(server, "apply");
            if (ChronosWorkshop.RACK) {
                if (mode.equals("bound")) mode = "apply";
                else commands(server, mode + " sleep");
                if (Boolean.getBoolean("lab.orderReplay")) commands(server, mode + " campfire");
                commands(server, mode + " dispatch", mode + " shulker", "workers " + workers, "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.SHULKER);
                return;
            }
            if (site.equals("idle")) {
                if (mode.equals("bound")) mode = "apply";
                else if (Boolean.getBoolean("lab.park") && !mode.equals("inline")) commands(server, mode + " sleep");
                if (ChronosWorkshop.DISPATCH && !mode.equals("inline")) commands(server, mode + " dispatch");
                if (mode.equals("inline")) mode = "apply";
                commands(server, mode + " campfire", mode + " standby", "workers " + workers, "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.CAMPFIRE);
                return;
            }
            if (site.equals("workshop")) {
                if (mode.equals("slots") && BarrelScan.ENABLED) {
                    workshop.barrels.select(true);
                    mode = "apply";
                }
                if (mode.equals("prior")) {
                    commands(server, "apply hopper", "capture " + capture);
                    runtime = Chronos.current(server.overworld(), Chronos.Site.HOPPER);
                    return;
                }
                if (mode.equals("pickup") || mode.equals("bottles")) {
                    commands(server, "apply " + mode, "capture " + capture);
                    runtime = Chronos.current(server.overworld(), Chronos.Site.valueOf(mode.toUpperCase(java.util.Locale.ROOT)));
                    return;
                }
                WorkshopSwitchback.configureMachines(server, mode);
                if (Boolean.getBoolean("lab.cadenceReplay")) commands(server, mode + " detector");
                commands(server, "workers " + workers, "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.PICKUP);
                return;
            }
            if (site.equals("poi") && mode.equals("ground")) {
                commands(server, "apply ground", "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.GROUND);
                return;
            }
            if (site.equals("poi") && mode.equals("routeshadow")) {
                commands(server, "apply ground", "apply poi", "shadow routes", "workers " + workers, "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.ROUTES);
                return;
            }
            if (site.equals("poi") && (mode.equals("lazy") || mode.equals("indexed"))) {
                commands(server, "apply ground", mode.equals("lazy") ? "observe poi" : "apply poi", "capture " + capture);
                runtime = Chronos.current(server.overworld(), Chronos.Site.POI);
                return;
            }
            boolean memo = mode.equals("memo");
            boolean burst = mode.equals("burst") || mode.equals("burstshadow");
            String action = mode.equals("burstshadow") ? "shadow" : memo || burst ? "apply" : mode;
            commands(server, action + " " + site);
            if (site.equals("forage") && Boolean.getBoolean("lab.indexed")) commands(server, "apply ground", "apply poi");
            if (site.equals("forage") || site.equals("explorer")) {
                if (Boolean.getBoolean("lab.forecasts")) commands(server, "shadow furnace", "shadow smoker");
                if (Boolean.getBoolean("lab.routeForecasts")) commands(server, "apply ground", "apply poi", "shadow routes");
                if (System.getProperty("lab.jobs") != null) commands(server, "jobs " + Integer.getInteger("lab.jobs"));
            }
            commands(server, "workers " + workers, "capture " + capture);
            if (burst) commands(server, "ground-burst true");
            if (memo || site.equals("ground") && workers > 0 && !burst) commands(server, "ground-memo true");
            runtime = Chronos.current(server.overworld(), Chronos.Site.valueOf(site.toUpperCase(java.util.Locale.ROOT)));
            return;
        }
        var limits = PredictionLane.Limits.defaults(workers);
        runtime = Chronos.start(server, Chronos.Mode.valueOf(mode.toUpperCase(java.util.Locale.ROOT)), capture,
                new PredictionLane.Limits(workers, Integer.getInteger("lab.jobs", limits.jobs()), limits.bytes(),
                        limits.batch(), limits.areaJobs(), limits.copyNanos()));
    }

    static void commands(MinecraftServer server, String... commands) {
        for (String command : commands) {
            if (server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "chronos " + command) != 1) {
                throw new AssertionError("Command failed: " + command);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void after(TickEvent.ServerTickEvent event) throws IOException {
        if (lifecycle != null && event.phase == TickEvent.Phase.END) lifecycle.after(event.getServer().overworld());
        if (engine != null && event.phase == TickEvent.Phase.END) engine.after(event.getServer().overworld());
        if (lab != null && event.phase == TickEvent.Phase.END) lab.finish(event.getServer());
    }

    private void finish(MinecraftServer server) throws IOException {
        if (reopened) {
            if (++step == 20) {
                if (Thread.getAllStackTraces().keySet().stream().anyMatch(thread -> thread.getName().startsWith("Chronos-"))) {
                    throw new AssertionError("Worker survived disconnect");
                }
                Files.writeString(Path.of("chronos-pass.txt"), "Reopened with all sites off after 60 ticks\n");
                lab = null;
            }
            return;
        }
        if (step >= warmup) {
            if (DistanceDemand.FLIGHT) DistanceDemand.endTick();
            if (observer != null) {
                if (searchDemand != null) searchDemand.end(observed);
                demand.add(observer);
                observer = null;
            }
            samples.add(new Sample(step, server.getTickCount(), generation, travel, System.nanoTime() - start, threads.getCurrentThreadCpuTime() - owner,
                    process.getProcessCpuTime() - cpu, threads.getCurrentThreadAllocatedBytes() - bytes, gcTime() - gc,
                    Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory(), wallNanos, intervalCpu, interaction,
                    server.tickTimes[server.getTickCount() % server.tickTimes.length], sensorNanos, sensorCpu, intervalOwner,
                    !villages.isEmpty() && villages.get(0).closing(step - warmup), nearbyPlayers(server.overworld()), stages));
            stages = null;
            if (Boolean.getBoolean("lab.parity")) for (var base : bases) observe(server.overworld(), base);
            if (workshop != null) workshop.observe(step - warmup);
            if (boxMenu != null) boxMenu.observe(server.overworld(), server.getPlayerList().getPlayers().get(0), step - warmup);
            if (cadence != null) cadence.observe(server.overworld(), step - warmup);
            if (range != null) range.observe(server.overworld(), step - warmup);
            if (pulses != null) pulses.finish(server.overworld(), step - warmup);
            if (heldMap != null) heldMap.observe(step - warmup);
            if (switchback != null) switchback.verify(server.overworld(), step - warmup);
        }
        if (flow != null && step >= 0) flow.finish(server.overworld(), step - warmup);
        if (++step < warmup + ticks) return;
        if (reload != null) {
            if (!reload.isDone()) throw new AssertionError("Resource reload still in flight");
            reload.getNow(null);
            reload = null;
        }
        String prefix = phase + "-" + modes[phase];
        if (flow != null) {
            Files.writeString(Path.of(prefix + "-flow.json"), new Gson().toJson(flow.samples));
            flow.samples.clear();
        }
        if (boxMenu != null) Files.writeString(Path.of(prefix + "-box.json"), new Gson().toJson(boxMenu.samples));
        if (range != null) Files.writeString(Path.of(prefix + "-range.json"), new Gson().toJson(range.samples));
        if (pulses != null) {
            Files.writeString(Path.of(prefix + "-pulses.json"), new Gson().toJson(pulses.samples));
            pulses.samples.clear();
        }
        if (cadence != null) {
            Files.writeString(Path.of(prefix + "-cadence.json"), new Gson().toJson(cadence.samples));
            cadence = null;
        }
        if (searchDemand != null) {
            Files.writeString(Path.of(prefix + "-searches.json"), new Gson().toJson(searchDemand));
            searchDemand = null;
        }
        if (switchback != null) {
            Chronos.start(server, Chronos.Mode.OFF, 0);
            Files.writeString(Path.of(prefix + "-arms.json"), new Gson().toJson(switchback.blocks));
            switchback = null;
        }
        if (ChronosSaves.ENABLED) ChronosSaves.finish(prefix);
        if (DistanceDemand.FLIGHT) DistanceDemand.finish(prefix);
        if (heldMap != null) heldMap.finish(prefix);
        int smelts = completed(server.overworld());
        Files.write(Path.of(prefix + ".csv"), states);
        Files.writeString(Path.of(prefix + "-ticks.json"), new Gson().toJson(samples));
        if (!previews.isEmpty()) {
            Files.writeString(Path.of(prefix + "-maps.json"), new Gson().toJson(previews));
            previews.clear();
        }
        if (workshop != null) Files.writeString(Path.of(prefix + "-workshop.json"), new Gson().toJson(workshop.result()));
        if (!demand.isEmpty()) {
            Files.writeString(Path.of(prefix + "-requests.json"), new Gson().toJson(demand));
            demand.clear();
        }
        if (!villages.isEmpty()) Files.writeString(Path.of(prefix + "-village.json"),
                new Gson().toJson(villages.stream().map(ChronosVillage::result).toList()));
        if (!villages.isEmpty()) Files.writeString(Path.of(prefix + "-goals.json"),
                new Gson().toJson(villages.stream().map(village -> village.goals(ticks)).toList()));
        if (navigation != null) {
            Files.writeString(Path.of(prefix + "-navigation.json"), new Gson().toJson(routes));
            routes.clear();
        }
        if (runtime != null) runtime.export(Path.of(prefix + "-trace.json"));
        if (machines >= 2 && phase == modes.length - 1 && server.isDedicatedServer()) {
            server.overworld().getBlockEntity(new BlockPos(325, 75, 8)).setChanged();
            Files.writeString(Path.of("checkpoint.txt"), checkpoint(server.overworld()));
            if (workshop != null) workshop.checkpoint();
        }
        boolean reopen = Boolean.getBoolean("lab.switch") && !server.isDedicatedServer() && phase == modes.length - 1;
        if (!reopen && runtime != null) Chronos.start(server, Chronos.Mode.OFF, 0);
        runtime = null;
        if (Boolean.getBoolean("lab.retained")) System.gc();
        Files.writeString(Path.of(prefix + "-work.json"), new Gson().toJson(java.util.Map.of(
                "sensorCalls", sensorCalls, "combats", combats, "journeys", journeys, "smelts", smelts, "areas", bases.size(),
                "processors", Runtime.getRuntime().availableProcessors(), "requestedGc", Boolean.getBoolean("lab.retained"),
                "stationary", observationStand != null,
                "afterBytes", Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())));
        states.clear();
        samples.clear();
        step = 0;
        if (++phase == modes.length) {
            Files.writeString(Path.of(reopen ? "chronos-reopen.txt" : "chronos-pass.txt"),
                    "Completed " + phase + " phases on " + bases.size() + " bases\n");
            lab = null;
            if (server.isDedicatedServer()) server.halt(false);
        }
    }

    private int nearbyPlayers(ServerLevel world) {
        int nearby = 0;
        for (var player : world.players()) {
            for (var base : bases) if (player.blockPosition().closerThan(base.pos.above(16), 80)) {
                nearby++;
                break;
            }
        }
        return nearby;
    }
}
