package art.arcane.auramchronos.smoke;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.material.Fluids;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.List;

public final class FlowReplay {
    private static final TicketType<Integer> TICKET = TicketType.create("chronos_flush", Integer::compareTo);
    private static final BlockPos BASE = new BlockPos(320, 180, 0);
    private static final int PERIOD = 160;
    private static final int RADIUS = 7;
    private final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private final LongOpenHashSet scheduled = new LongOpenHashSet();
    private final List<BlockPos> centers = new ArrayList<>();
    private ServerLevel level;
    private int calls, announced, outlets;
    private long nanos, cpu, order;
    record Sample(int step, int calls, int announced, int outlets, long order, int filled, int water,
                  int pending, long state, long nanos, long cpu) {}
    final List<Sample> samples = new ArrayList<>();

    static FlowReplay create(int warmup, int ticks) {
        int decks = Integer.getInteger("lab.flushDecks", 0);
        if (decks == 0) return null;
        if (decks < 0 || decks > 24 || warmup % PERIOD != 0 || ticks % PERIOD != 0)
            throw new IllegalArgumentException("Use 1..24 decks and complete 160-tick flush cycles");
        var replay = new FlowReplay();
        for (int deck = 0; deck < decks; deck++) replay.centers.add(BASE.above(deck * 5));
        return replay;
    }

    void load(ServerLevel world) {
        for (int east : new int[] {-RADIUS, RADIUS}) for (int south : new int[] {-RADIUS, RADIUS}) {
            var chunk = new ChunkPos(BASE.offset(east, 0, south));
            world.getChunkSource().addRegionTicket(TICKET, chunk, 2, 0, true);
        }
    }

    void install(ServerLevel world) {
        for (var center : centers) {
            for (var pos : BlockPos.betweenClosed(center.offset(-RADIUS, -1, -RADIUS), center.offset(RADIUS, -1, RADIUS)))
                world.setBlock(pos.immutable(), Blocks.STONE.defaultBlockState(), 2);
            world.setBlockAndUpdate(center.above(), Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.DOWN));
            var dispenser = (DispenserBlockEntity) world.getBlockEntity(center.above());
            dispenser.setItem(0, new ItemStack(Items.WATER_BUCKET));
        }
    }

    void start(ServerLevel world, int step) {
        level = world;
        calls = announced = outlets = 0;
        nanos = cpu = order = 0;
        int turn = step % PERIOD;
        if (turn == 0 || turn == 60 || turn == 2 || turn == 62) {
            var power = turn == 0 || turn == 60 ? Blocks.REDSTONE_BLOCK : Blocks.AIR;
            for (var center : centers) world.setBlockAndUpdate(center.above(2), power.defaultBlockState());
        }
    }

    public boolean measuring(Object world, BlockPos origin) {
        int height = origin.getY() - BASE.getY();
        return world == level && height >= 0 && height % 5 == 0 && height / 5 < centers.size()
                && Math.abs(origin.getX() - BASE.getX()) <= RADIUS && Math.abs(origin.getZ() - BASE.getZ()) <= RADIUS;
    }

    public long ownerCpu() { return threads.getCurrentThreadCpuTime(); }

    public void record(BlockPos origin, Direction back, int result, long elapsed, long owner) {
        calls++;
        if (scheduled.contains(origin.asLong())) announced++;
        if (result != 1000) outlets++;
        order = order * 1000003 + origin.asLong() * 10007 + back.ordinal() * 1009L + result;
        nanos += elapsed;
        cpu += owner;
    }

    void finish(ServerLevel world, int step) {
        level = null;
        scheduled.clear();
        int filled = 0, water = 0;
        long state = 0;
        for (var center : centers) {
            var dispenser = (DispenserBlockEntity) world.getBlockEntity(center.above());
            if (dispenser.getItem(0).is(Items.WATER_BUCKET)) filled++;
            for (var pos : BlockPos.betweenClosed(center.offset(-RADIUS, 0, -RADIUS), center.offset(RADIUS, 0, RADIUS))) {
                var fluid = world.getFluidState(pos);
                if (!fluid.isEmpty()) water++;
                boolean pending = world.getFluidTicks().hasScheduledTick(pos, Fluids.WATER)
                        || world.getFluidTicks().hasScheduledTick(pos, Fluids.FLOWING_WATER);
                if (pending) scheduled.add(pos.asLong());
                state = state * 1000003 + fluid.getAmount() + (fluid.isSource() ? 16 : 0) + (pending ? 32 : 0);
            }
        }
        if (step >= 0) samples.add(new Sample(step, calls, announced, outlets, order, filled, water, scheduled.size(), state, nanos, cpu));
    }
}
