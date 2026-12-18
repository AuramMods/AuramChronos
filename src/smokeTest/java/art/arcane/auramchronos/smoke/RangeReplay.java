package art.arcane.auramchronos.smoke;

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
import java.util.List;
import java.util.Map;

public final class RangeReplay {
    private static final TicketType<Integer> TICKET = TicketType.create("chronos_range", Integer::compareTo);
    private static final ChunkPos CENTER = new ChunkPos(26, 1);
    public static final boolean PROBE = Boolean.getBoolean("lab.rangeProbe");
    private final int[] sizes;
    private final Map<TickingBlockEntity, ChunkPos> entries = new IdentityHashMap<>();
    private final List<HopperBlockEntity> clocks = new ArrayList<>();
    private final List<BlockPos> installed = new ArrayList<>();
    private ChunkPos previous;
    private int visits, runs, calls;
    private record Sample(int step, int installed, int runs, int visits, int calls, int ticking, int advanced) {}
    final List<Sample> samples = new ArrayList<>();

    static RangeReplay create(int phases) {
        String layout = System.getProperty("lab.range");
        if (layout == null) return null;
        int[] sizes = Arrays.stream(layout.split(",", -1)).mapToInt(Integer::parseInt).toArray();
        if (sizes.length != phases || Arrays.stream(sizes).anyMatch(size -> size < 0 || size > 1024))
            throw new IllegalArgumentException("Specify 0..1024 machines per chunk for each phase");
        return new RangeReplay(sizes);
    }

    private RangeReplay(int[] sizes) { this.sizes = sizes; }

    void load(ServerLevel world) {
        for (var chunk : ChunkPos.rangeClosed(CENTER, 1).toList())
            world.getChunkSource().addRegionTicket(TICKET, chunk, 0, 0);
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
        visits = runs = calls = 0;
        previous = null;
        if (!PROBE) return;
        if (step == 20 || step == 80) world.getChunkSource().addRegionTicket(TICKET, CENTER, 2, 1);
        if (step == 50 || step == 110) world.getChunkSource().removeRegionTicket(TICKET, CENTER, 2, 1);
    }

    public void visit(Object ticker, boolean dispatch) {
        var chunk = entries.get(ticker);
        if (dispatch) {
            if (chunk != null) calls++;
        } else {
            if (chunk != null) {
                visits++;
                if (chunk != previous) runs++;
            }
            previous = chunk;
        }
    }

    void observe(ServerLevel world, int step) {
        int ticking = 0, advanced = 0;
        for (var hopper : clocks) {
            if (world.shouldTickBlocksAt(hopper.getBlockPos())) ticking++;
            if (hopper.getLastUpdateTime() == world.getGameTime()) advanced++;
        }
        samples.add(new Sample(step, installed.size(), runs, visits, calls, ticking, advanced));
    }
}
