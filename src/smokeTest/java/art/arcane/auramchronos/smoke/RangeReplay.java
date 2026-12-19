package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.TickOrder;
import art.arcane.auramchronos.smoke.mixin.ChronosTickerAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public final class RangeReplay {
    private static final TicketType<Integer> TICKET = TicketType.create("chronos_range", Integer::compareTo);
    private static final ChunkPos CENTER = new ChunkPos(26, 1);
    public static final boolean PROBE = Boolean.getBoolean("lab.rangeProbe");
    private static final boolean ACTIVE = Boolean.getBoolean("lab.rangeActive");
    private static final boolean CHANGE = Boolean.getBoolean("lab.rangeChanges");
    private final int[] sizes;
    private final Map<TickingBlockEntity, ChunkPos> entries = new IdentityHashMap<>();
    private final List<HopperBlockEntity> clocks = new ArrayList<>();
    private final List<BlockPos> installed = new ArrayList<>();
    private final List<TickingBlockEntity> retired = new ArrayList<>();
    private final List<TickingBlockEntity> expected = new ArrayList<>();
    private final List<TickingBlockEntity> heads = new ArrayList<>();
    private final List<Object> visited = new ArrayList<>();
    private ChunkPos previous;
    private int visits, runs, calls, nativeVisits;
    private record Sample(int step, int installed, int runs, int visits, int calls, int ticking, int advanced,
                          int nativeRuns, int retired, int nativeVisits) {}
    final List<Sample> samples = new ArrayList<>();

    static RangeReplay create(int phases) {
        String layout = System.getProperty("lab.range");
        if (layout == null) return null;
        int[] sizes = Arrays.stream(layout.split(",", -1)).mapToInt(Integer::parseInt).toArray();
        if (sizes.length != phases || Arrays.stream(sizes).anyMatch(size -> size < 0 || size > 1024))
            throw new IllegalArgumentException("Specify 0..1024 machines per chunk for each phase");
        if (PROBE && ACTIVE || CHANGE && (!PROBE || Arrays.stream(sizes).anyMatch(size -> size < 3)))
            throw new IllegalArgumentException("Use rangeChanges with a rangeProbe of at least three machines per chunk, not rangeActive");
        return new RangeReplay(sizes);
    }

    private RangeReplay(int[] sizes) { this.sizes = sizes; }

    void load(ServerLevel world) {
        for (var chunk : ChunkPos.rangeClosed(CENTER, 1).toList())
            world.getChunkSource().addRegionTicket(TICKET, chunk, 0, 0);
        if (ACTIVE) world.getChunkSource().addRegionTicket(TICKET, CENTER, 2, 1);
    }

    void install(ServerLevel world, int phase) {
        samples.clear();
        if (phase > 0 && sizes[phase] == sizes[phase - 1]) return;
        for (var pos : installed) world.removeBlock(pos, false);
        installed.clear();
        entries.clear();
        clocks.clear();
        for (var chunk : ChunkPos.rangeClosed(CENTER, 1).toList()) {
            var tickers = ((ChronosTickerAccess) world.getChunk(chunk.x, chunk.z)).chronosSmoke$tickers();
            for (int index = 0; index < sizes[phase]; index++) {
                var pos = chunk.getBlockAt(index & 15, 180 + (index >> 8), index >> 4 & 15);
                var block = switch (index % 3) {
                    case 0 -> Blocks.HOPPER;
                    case 1 -> Blocks.SMOKER;
                    default -> Blocks.FURNACE;
                };
                world.setBlockAndUpdate(pos, block.defaultBlockState());
                if (index == 0) clocks.add((HopperBlockEntity) world.getBlockEntity(pos));
                var ticker = tickers.get(pos);
                if (ticker == null || entries.put(ticker, chunk) != null) throw new AssertionError("Missing ticker at " + pos);
                installed.add(pos);
            }
        }
    }

    void change(ServerLevel world, int step) {
        visits = runs = calls = nativeVisits = 0;
        previous = null;
        if (!PROBE) return;
        retired.clear();
        if (CHANGE && (step == 10 || step == 35 || step == 65 || step == 90)) {
            var pos = installed.get(4 * (installed.size() / 9) + 1);
            var tickers = ((ChronosTickerAccess) world.getChunkAt(pos)).chronosSmoke$tickers();
            for (var block : List.of(Blocks.FURNACE, Blocks.SMOKER)) {
                var old = tickers.get(pos);
                var chunk = entries.remove(old);
                retired.add(old);
                world.removeBlock(pos, false);
                world.setBlockAndUpdate(pos, block.defaultBlockState());
                var replacement = tickers.get(pos);
                if (chunk == null || replacement == null || replacement == old || entries.put(replacement, chunk) != null)
                    throw new AssertionError("Expected new wrapper at " + pos);
            }
        }
        if (step == 20 || step == 80) world.getChunkSource().addRegionTicket(TICKET, CENTER, 2, 1);
        if (step == 50 || step == 110) world.getChunkSource().removeRegionTicket(TICKET, CENTER, 2, 1);
        expected.clear();
        heads.clear();
        visited.clear();
        ChunkPos last = null;
        for (var entry : ((MachineDispatch.Order) world).auramchronos$order()) {
            var chunk = entries.get(entry);
            if (chunk != null) {
                expected.add(entry);
                if (chunk != last) heads.add(entry);
            }
            last = chunk;
        }
        if (expected.size() != installed.size()) throw new AssertionError("Missing installed wrapper at " + step);
    }

    public void dispatch(Object ticker) {
        if (entries.containsKey(ticker) && !expected.isEmpty() && expected.get(calls++) != ticker)
            throw new AssertionError("Out of order dispatch");
    }

    public void visit(Object ticker, Iterator<?> iterator) {
        var chunk = entries.get(ticker);
        if (chunk != null) {
            visited.add(ticker);
            visits++;
            if (!(iterator instanceof TickOrder.Cursor<?>)) nativeVisits++;
            if (chunk != previous) runs++;
        }
        previous = chunk;
    }

    void observe(ServerLevel world, int step) {
        int ticking = 0, advanced = 0;
        for (var hopper : clocks) {
            if (world.shouldTickBlocksAt(hopper.getBlockPos())) ticking++;
            if (hopper.getLastUpdateTime() == world.getGameTime()) advanced++;
        }
        if (PROBE) {
            if (!visited.equals(expected) && !visited.equals(heads)) throw new AssertionError("Out of order visits at " + step);
            for (var entry : retired) if (((MachineDispatch.Order) world).auramchronos$order().contains(entry))
                throw new AssertionError("Retired ticker still present at " + step);
            expected.clear();
        }
        samples.add(new Sample(step, installed.size(), runs, visits, calls, ticking, advanced, heads.size(), retired.size(), nativeVisits));
    }
}
