package art.arcane.auramchronos.smoke;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ObserverBlock;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

public final class PulseReplay {
    private static final TicketType<Integer> TICKET = TicketType.create("chronos_pulses", Integer::compareTo);
    private static final boolean PROOF = Boolean.getBoolean("lab.pulseProof");
    private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private final List<BlockPos> positions = new ArrayList<>();
    private Object scheduler;
    private int chunks, ready, total, remaining, observers;
    private long nanos, cpu, order;
    record Sample(int step, int chunks, int ready, int total, int remaining, int observers, long order,
                  int powered, long state, long nanos, long cpu) {}
    final List<Sample> samples = new ArrayList<>();

    static PulseReplay create() {
        int side = Integer.getInteger("lab.pulses", 0);
        if (side < 0 || side > 64) throw new IllegalArgumentException("Expected 0..64 observer pairs per side");
        if (side == 0) return null;
        var replay = new PulseReplay();
        for (int row = 0; row < side; row++) {
            for (int column = 0; column < side; column++) {
                var lower = new BlockPos(320 - side + 2 * column, 180, 2 * row - side);
                replay.positions.add(lower);
                replay.positions.add(lower.above());
            }
        }
        return replay;
    }

    void load(ServerLevel world) {
        positions.stream().map(ChunkPos::new).distinct().forEach(chunk ->
                world.getChunkSource().addRegionTicket(TICKET, chunk, 2, 0, true));
    }

    void install(ServerLevel world) {
        for (var pos : positions) {
            var direction = pos.getY() == 180 ? Direction.UP : Direction.DOWN;
            world.setBlockAndUpdate(pos, Blocks.OBSERVER.defaultBlockState().setValue(ObserverBlock.FACING, direction));
        }
    }

    void start(ServerLevel world) {
        scheduler = world.getBlockTicks();
        chunks = ready = total = remaining = observers = 0;
        nanos = cpu = order = 0;
    }

    public boolean measuring(Object source) { return source == scheduler; }

    public void measure(long time, int limit, Queue<LevelChunkTicks<?>> sources, Queue<ScheduledTick<?>> output,
                        Operation<Void> drain) {
        chunks = sources.size();
        if (PROOF) for (var source : sources) total += source.count();
        long start = System.nanoTime(), before = threads.getCurrentThreadCpuTime();
        drain.call(time, limit);
        cpu = threads.getCurrentThreadCpuTime() - before;
        nanos = System.nanoTime() - start;
        ready = output.size();
        remaining = sources.size();
        if (PROOF) for (var tick : output) {
            if (tick.type() != Blocks.OBSERVER) continue;
            observers++;
            order = order * 1000003 + tick.pos().asLong();
        }
        scheduler = null;
    }

    void finish(ServerLevel world, int step) {
        if (scheduler != null) throw new AssertionError("Missed block scheduler at " + step);
        int powered = 0;
        long state = 0;
        if (PROOF) for (var pos : positions) {
            boolean on = world.getBlockState(pos).getValue(ObserverBlock.POWERED);
            if (on) powered++;
            state = state * 1000003 + (on ? 1 : 0) + (world.getBlockTicks().hasScheduledTick(pos, Blocks.OBSERVER) ? 2 : 0);
        }
        samples.add(new Sample(step, chunks, ready, total, remaining, observers, order, powered, state, nanos, cpu));
    }
}
