package art.arcane.auramchronos.smoke;

import com.google.gson.Gson;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class ChronosWorkshop {
    public static final boolean DISPATCH = Boolean.getBoolean("lab.dispatch");
    public interface BoundProbe {
        BlockEntity chronosSmoke$machine();
    }
    public interface WrapperProbe {
        void chronosSmoke$outerVisit();
    }
    private enum Row { OPEN, LOCKED, BLOCKED, FEEDING, EMPTY_STAND, BOTTLES, BREW, SMOKE, CAMPFIRE, TRAPPED, RACK, INLET }
    private record Station(Row row, BlockEntity machine, Container output, ItemEntity trapped) {}
    private static boolean continuousInlet(BlockPos pos) {
        return Math.floorMod(pos.getX(), 8) == 5;
    }
    private record Saved(long position, String block, String data) {
        Saved(BlockEntity machine) {
            this(machine.getBlockPos().asLong(), machine.getBlockState().toString(), machine.saveWithoutMetadata().toString());
        }
    }
    public static final class Cost {
        long calls, bodies, nanos, visits, bound;
        private Pulls pulls;
        private Map<Long, List<Integer>> outer;
        private int attempts;
        private Map<Long, List<CampfireWindow.Decision>> predictions;

        public void predict(CampfireWindow window, CampfireBlockEntity fire) {
            attempts++;
            window.predict(fire);
        }

        public void verify(CampfireWindow window, CampfireBlockEntity fire, BlockState state) {
            if (predictions == null) predictions = new java.util.LinkedHashMap<>();
            predictions.computeIfAbsent(fire.getBlockPos().asLong(), ignored -> new ArrayList<>()).add(window.verify(fire, state));
        }

        long joins, lockedJoins, lockedHits, lockedNanos, unlocks, tickedDrops, insideDrops;
        public void contact(boolean locked, boolean hit, long elapsed) {
            joins++;
            if (!locked) return;
            lockedJoins++;
            if (hit) lockedHits++;
            lockedNanos += elapsed;
        }
        SectionProbe sections;
        public void add(long elapsed) { calls++; nanos += elapsed; }
        public SectionProbe sections() {
            if (sections == null) sections = new SectionProbe();
            return sections;
        }
    }
    public static final class Pulls {
        private long moved, movedNanos, failed, failedNanos, otherHandler;

        public void record(boolean paired, boolean transferred, long elapsed) {
            if (!paired) otherHandler++;
            else if (transferred) {
                moved++;
                movedNanos += elapsed;
            } else {
                failed++;
                failedNanos += elapsed;
            }
        }
    }

    public static Pulls pulls(HopperBlockEntity hopper) {
        if (!(hopper.getLevel() instanceof ServerLevel world)) return null;
        var cost = cost(world, hopper);
        return cost == null ? null : cost.pulls;
    }
    private final List<Station> stations = new ArrayList<>();
    final BarrelScan barrels = new BarrelScan();
    final HopperContents contents;
    private final List<ItemEntity> drops = new ArrayList<>();
    private final Map<Row, Cost> costs = new EnumMap<>(Row.class);
    private final Map<BlockEntity, Cost> byMachine = new IdentityHashMap<>();
    private final List<String> events = new ArrayList<>();
    private Map<Row, Integer> initial = Map.of();
    private final int copies = Integer.getInteger("lab.workshop", 0);
    private static final boolean CENSUS = Boolean.getBoolean("lab.census");
    static final boolean IDLE = "idle".equals(System.getProperty("lab.site"));
    static final boolean RACK = "rack".equals(System.getProperty("lab.site"));
    static final boolean COMBINED = Boolean.getBoolean("lab.combined") && switch (System.getProperty("lab.site", "")) {
        case "explorer", "forage" -> true;
        default -> false;
    };
    static final boolean SCHEDULER = Boolean.getBoolean("lab.scheduler") && (COMBINED || "workshop".equals(System.getProperty("lab.site")));
    private static final boolean SELECTIVE = System.getProperty("lab.censusWindows") != null;
    private final BitSet censusWindows = new BitSet();
    private boolean measuring;
    private final boolean replay = Boolean.getBoolean("lab.workshopReplay");
    private final boolean stagger = Boolean.getBoolean("lab.stagger");
    private final EnumSet<Row> rows = EnumSet.noneOf(Row.class);

    ChronosWorkshop(int windows) {
        contents = HopperContents.ENABLED ? new HopperContents(windows) : null;
        if (copies < 1 || copies > 256) throw new IllegalArgumentException("lab.workshop must be 1..256");
        if (SELECTIVE) {
            if (CENSUS) throw new IllegalArgumentException("Choose census or censusWindows");
            for (String index : System.getProperty("lab.censusWindows").split(",", -1)) {
                int phase = Integer.parseInt(index);
                if (phase < 0 || phase >= windows) throw new IllegalArgumentException("Unknown census window " + phase);
                censusWindows.set(phase);
            }
        }
        String selection = System.getProperty("lab.rows", "all");
        if (selection.equals("all")) rows.addAll(EnumSet.range(Row.OPEN, Row.CAMPFIRE));
        else for (String name : selection.split(",", -1)) rows.add(Row.valueOf(name));
    }

    public static Cost cost(ServerLevel world, BlockEntity machine) {
        if ((!CENSUS && !SELECTIVE) || !world.getServer().isSameThread()) return null;
        var workshop = ChronosLab.workshop();
        return workshop == null || !workshop.measuring ? null : workshop.byMachine.get(machine);
    }

    public static void entered(BlockEntity machine) {
        if (!(IDLE || RACK || SCHEDULER) || !(machine.getLevel() instanceof ServerLevel world)) return;
        var cost = cost(world, machine);
        if (cost != null) cost.bodies++;
    }

    public static void dispatch(BlockEntity machine, boolean bound) {
        if (!(machine.getLevel() instanceof ServerLevel world)) return;
        var cost = cost(world, machine);
        if (cost == null) return;
        if (bound) cost.bound++;
        else cost.visits++;
    }

    public static void outer(BlockEntity machine) {
        if (!(machine.getLevel() instanceof ServerLevel world)) return;
        if (BoxMenuReplay.ENABLED && ChronosLab.boxMenu() != null) ChronosLab.boxMenu().visit(machine);
        if (machine instanceof net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity) ChronosLab.detectorVisit(machine);
        var cost = cost(world, machine);
        if (cost == null) return;
        if (cost.outer == null) cost.outer = new java.util.LinkedHashMap<>();
        cost.outer.computeIfAbsent(machine.getBlockPos().asLong(), ignored -> new ArrayList<>()).add(world.getServer().getTickCount());
    }

    void probe(ServerLevel world, int tick) {
        var station = stations.get(tick % stations.size());
        var current = world.getBlockEntity(station.machine.getBlockPos());
        if (current != station.machine) throw new AssertionError("Replaced station " + station);
        if (current instanceof Container inventory) inventory.getItem(0).getCount();
    }

    void clear(int phase) {
        if (contents != null) contents.begin(phase);
        if (BarrelScan.ENABLED) barrels.clear();
        measuring = CENSUS || censusWindows.get(phase);
        for (var drop : drops) drop.discard();
        drops.clear();
        stations.clear();
        byMachine.clear();
        costs.clear();
        events.clear();
    }

    void startMeasurement() {
        if (contents != null) contents.reset();
        if (BarrelScan.ENABLED) barrels.reset();
        for (var cost : costs.values()) {
            cost.calls = cost.bodies = cost.nanos = 0;
            cost.visits = cost.bound = 0;
            cost.outer = null;
            cost.joins = cost.lockedJoins = cost.lockedHits = cost.lockedNanos = 0;
            cost.sections = null;
            cost.predictions = null;
            cost.attempts = 0;
        }
        if (measuring && rows.contains(Row.INLET)) costs.get(Row.INLET).pulls = new Pulls();
        initial = totals();
    }

    void checkpoint() throws IOException {
        if (!replay) return;
        var saved = new ArrayList<Saved>();
        for (var station : stations) {
            saved.add(new Saved(station.machine));
            if (station.output instanceof BlockEntity barrel) saved.add(new Saved(barrel));
        }
        Files.writeString(Path.of("checkpoint-workshop.json"), new Gson().toJson(saved));
    }

    static String restart(ServerLevel world, Path checkpoint, boolean recordBaseline) throws IOException {
        Saved[] saved = new Gson().fromJson(Files.readString(checkpoint), Saved[].class);
        if (saved.length == 0) throw new AssertionError("Empty workshop checkpoint");
        var observed = new ArrayList<Saved>(saved.length);
        int changed = 0;
        for (var record : saved) {
            var pos = BlockPos.of(record.position);
            var machine = world.getBlockEntity(pos);
            if (machine == null || !record.block.equals(machine.getBlockState().toString()))
                throw new AssertionError("Workshop block mismatch at " + pos + ": " + record.block + " vs " + world.getBlockState(pos));
            var actual = new Saved(machine);
            observed.add(actual);
            try {
                if (!TagParser.parseTag(record.data).equals(TagParser.parseTag(actual.data))) {
                    if (!recordBaseline) throw new AssertionError("Workshop restart mismatch at " + pos + ": " + record + " vs " + actual);
                    changed++;
                }
            } catch (CommandSyntaxException invalid) {
                throw new IOException("Invalid workshop checkpoint at " + pos, invalid);
            }
        }
        Files.writeString(Path.of("restarted-workshop.json"), new Gson().toJson(observed));
        return recordBaseline ? "recorded=" + saved.length + " changedNBT=" + changed : "verified=" + saved.length;
    }

    void reset(ServerLevel world, BlockPos origin) {
        for (var row : rows) {
            for (int index = 0; index < copies; index++) {
                int pitch = rows.contains(Row.INLET) ? 48 : rows.contains(Row.RACK) ? 44 : 40;
                var pos = origin.offset(7 - index % 8 * 2, 32 + row.ordinal() * 4 + index / 64 * pitch, index / 8 % 8 * 2 - 8);
                var addresses = row == Row.INLET ? List.of(pos, pos.east(), pos.north(), pos.above(), pos.east().above())
                        : List.of(pos, pos.east(), pos.north());
                for (var address : addresses) {
                    if (world.getBlockEntity(address) instanceof Container container) container.clearContent();
                    else if ((IDLE || SCHEDULER) && world.getBlockEntity(address) instanceof CampfireBlockEntity fire) fire.clearContent();
                    world.removeBlock(address, false);
                }
                var state = switch (row) {
                    case EMPTY_STAND, BOTTLES, BREW -> Blocks.BREWING_STAND.defaultBlockState();
                    case SMOKE -> Blocks.SMOKER.defaultBlockState();
                    case RACK -> Blocks.SHULKER_BOX.defaultBlockState();
                    case CAMPFIRE -> Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, !IDLE || index % 2 == 0);
                    default -> Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST);
                };
                if (row == Row.CAMPFIRE) CampfireWindow.place(world, pos, state);
                else world.setBlockAndUpdate(pos, state);
                var machine = world.getBlockEntity(pos);
                Container output = null;
                if (state.is(Blocks.HOPPER)) {
                    if (contents != null) contents.register(machine, row.name());
                    world.setBlockAndUpdate(pos.east(), Blocks.BARREL.defaultBlockState());
                    output = (Container) world.getBlockEntity(pos.east());
                    if (row == Row.INLET) {
                        var chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH);
                        world.setBlockAndUpdate(pos.above(), chest);
                        world.setBlockAndUpdate(pos.east().above(), chest.setValue(ChestBlock.TYPE, ChestType.RIGHT));
                        if (world.getBlockState(pos.above()).getValue(ChestBlock.TYPE) != ChestType.LEFT)
                            throw new AssertionError("Unpaired intake at " + pos);
                        if (continuousInlet(pos)) ((Container) world.getBlockEntity(pos.above())).setItem(0, new ItemStack(Items.CARROT, 64));
                    }
                    if (row == Row.LOCKED || row == Row.TRAPPED)
                        world.setBlockAndUpdate(pos.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                    if (row == Row.BLOCKED || row == Row.FEEDING)
                        ((Container) machine).setItem(0, new ItemStack(Items.CARROT, 64));
                    if (row == Row.BLOCKED) for (int slot = 0; slot < output.getContainerSize(); slot++)
                        output.setItem(slot, new ItemStack(Items.CARROT, 64));
                } else if (row == Row.RACK) {
                    ((Container) machine).setItem(4, new ItemStack(Items.STONE, 32));
                    if (index % 8 == 0) {
                        world.setBlockAndUpdate(pos.east(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST));
                        output = (Container) world.getBlockEntity(pos.east());
                        output.setItem(0, new ItemStack(Items.CARROT, 64));
                    }
                } else if (row == Row.BOTTLES || row == Row.BREW) {
                    var stand = (Container) machine;
                    stand.setItem(0, PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.WATER));
                    if (row == Row.BREW) {
                        stand.setItem(3, new ItemStack(Items.NETHER_WART));
                        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
                    }
                } else if (row == Row.SMOKE) {
                    ((Container) machine).setItem(0, new ItemStack(Items.BEEF, 17));
                    ((Container) machine).setItem(1, new ItemStack(Items.COAL, 26));
                }
                if ((IDLE || SCHEDULER) && (row == Row.BOTTLES || row == Row.EMPTY_STAND))
                    ((Container) machine).setItem(4, new ItemStack(Items.BLAZE_POWDER));
                ItemEntity trapped = row == Row.TRAPPED ? drop(world, pos, 64) : null;
                stations.add(new Station(row, machine, output, trapped));
                if (BarrelScan.ENABLED && row == Row.BLOCKED) barrels.register(machine, output);
                if (measuring) byMachine.put(machine, costs.computeIfAbsent(row, ignored -> new Cost()));
                if (measuring && trapped != null && index == 0) {
                    var cost = byMachine.get(machine);
                    long before = cost.lockedHits;
                    HopperBlockEntity.entityInside(world, pos, machine.getBlockState(), trapped, (HopperBlockEntity) machine);
                    if (cost.lockedHits != before + 1 || trapped.isRemoved()) throw new AssertionError("Contact calibration failed");
                }
            }
        }
    }

    private ItemEntity drop(ServerLevel world, BlockPos pos, int count) {
        var drop = new ItemEntity(world, pos.getX() + .5, pos.getY() + 1.125, pos.getZ() + .5,
                new ItemStack(Items.CARROT, count), 0, 0, 0);
        if (!world.addFreshEntity(drop)) throw new AssertionError("Missing workshop drop");
        drops.add(drop);
        return drop;
    }

    void change(ServerLevel world, int tick) {
        if (tick < 24 || tick > (stagger ? 95 : 64) || !stagger && tick != 24 && tick != 64) return;
        int index = 0;
        int lit = 0;
        for (var station : stations) {
            int stationIndex = index++;
            int local = stagger ? tick - (stationIndex % 32) : tick;
            if (local != 24 && local != 64) continue;
            var pos = station.machine.getBlockPos();
            switch (station.row) {
                case INLET -> {
                    if (continuousInlet(pos)) continue;
                    var source = (Container) world.getBlockEntity(local == 24 ? pos.above() : pos.east().above());
                    if (!source.isEmpty()) throw new AssertionError("Intake still occupied at " + pos);
                    source.setItem(26, new ItemStack(Items.CARROT, 4));
                }
                case RACK -> {
                    if (station.output != null && !station.machine.triggerEvent(ShulkerBoxBlockEntity.EVENT_SET_OPEN_COUNT,
                            local == 24 ? 1 : 0)) throw new AssertionError("Missing lid event");
                }
                case OPEN -> drop(world, pos, 1);
                case TRAPPED -> {
                    if (local != 64) continue;
                    if (measuring) {
                        var cost = byMachine.get(station.machine);
                        cost.unlocks++;
                        if (station.trapped.tickCount > 0) cost.tickedDrops++;
                        if (!station.trapped.isRemoved() && station.trapped.blockPosition().equals(pos)) cost.insideDrops++;
                    }
                    station.trapped.setPos(pos.getX() + .5, pos.getY() + 1.125, pos.getZ() + .5);
                    station.trapped.setDeltaMovement(0, 0, 0);
                    world.removeBlock(pos.north(), false);
                }
                case BLOCKED -> station.output.getItem(0).shrink(1);
                case LOCKED -> {
                    world.setBlockAndUpdate(pos.north(), (local == 24 ? Blocks.AIR : Blocks.REDSTONE_BLOCK).defaultBlockState());
                    ((Container) station.machine).setItem(0, new ItemStack(Items.CARROT, 4));
                }
                case BOTTLES -> ((Container) station.machine).setItem(0, local == 24 ? ItemStack.EMPTY :
                        PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.WATER));
                case CAMPFIRE -> {
                    if (!(IDLE || SCHEDULER) || !station.machine.getBlockState().getValue(CampfireBlock.LIT)) continue;
                    if (SCHEDULER && stationIndex % 8 != 0) continue;
                    var fire = (CampfireBlockEntity) station.machine;
                    if (IDLE && (CampfireWindow.ENABLED || DISPATCH) && lit++ % 2 != 0) {
                        if (local == 64) {
                            var slots = fire.getItems();
                            slots.set(0, new ItemStack(Items.BEEF));
                            slots.set(0, ItemStack.EMPTY);
                        }
                        continue;
                    }
                    if (local == 24) {
                        if (!fire.placeFood(null, new ItemStack(Items.BEEF), 200)) throw new AssertionError("Missing food");
                    } else world.setBlockAndUpdate(pos, fire.getBlockState().setValue(CampfireBlock.LIT, false));
                }
                default -> { }
            }
        }
    }

    void observe(int tick) {
        if (!replay) return;
        for (var station : stations) {
            var machine = station.machine;
            var state = machine.saveWithoutMetadata();
            String drop = station.trapped == null ? "" : ":drop=" + (station.trapped.isRemoved() ? 0 : station.trapped.getItem().getCount());
            String lid = machine instanceof ShulkerBoxBlockEntity box ? ":lid=" + box.getAnimationStatus()
                    + "," + box.getProgress(0) + "," + box.getProgress(1) : "";
            events.add(tick + ":" + station.row + ":" + machine.getBlockPos().asLong() + ":" + machine.getBlockState()
                    + ":" + state + ":" + (station.output == null ? "" : station.output.getItem(0).getCount()) + drop + lid);
        }
    }

    Map<Row, Integer> totals() {
        var totals = new EnumMap<Row, Integer>(Row.class);
        for (var station : stations) {
            int count = switch (station.row) {
                case CAMPFIRE -> 0;
                case RACK -> ((Container) station.machine).getItem(0).getCount();
                case SMOKE -> ((Container) station.machine).getItem(2).getCount();
                case EMPTY_STAND, BOTTLES, BREW -> PotionUtils.getPotion(((Container) station.machine).getItem(0)) == Potions.AWKWARD ? 1 : 0;
                case BLOCKED -> 64 - ((Container) station.machine).getItem(0).getCount();
                default -> station.output.getItem(0).getCount();
            };
            totals.merge(station.row, count, Integer::sum);
        }
        return totals;
    }

    Map<String, Object> result() {
        Map<String, Object> result = new java.util.LinkedHashMap<>(Map.of("stations", stations.size(),
                "initial", initial, "completed", totals(), "costs", costs, "events", events));
        if (BarrelScan.ENABLED) result.put("barrels", barrels.counts());
        if (contents != null) result.put("hopperContents", contents.counts());
        return result;
    }
}
