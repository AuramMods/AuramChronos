package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.BorderStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;

import java.util.Iterator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;

public final class MachineEngine extends EventOrder<TickingBlockEntity> {
    public static final boolean INSTALLED = Boolean.getBoolean("auramchronos.engine");
    private final ServerLevel world;
    private final boolean sable = ModList.get().isLoaded("sable");
    private boolean enabled = true;
    private double centerX, centerZ, diameter;
    private final Map<Long, Set<Interval.Handle>> blocks = new HashMap<>();

    public interface Access {
        Interval.Handle auramchronos$interval();
        void auramchronos$interval(Interval.Handle handle);
    }

    public interface Input {
        void auramchronos$watch(Interval.Handle handle);
    }

    public interface Machine extends Access {
        Interval auramchronos$transition(ServerLevel world, BlockPos pos, BlockState state);
        void auramchronos$subscribe(Interval.Handle handle);
    }

    public MachineEngine(ServerLevel world, List<TickingBlockEntity> initial) {
        this.world = world;
        addAll(initial);
    }

    private static MachineEngine engine(Level level) {
        return INSTALLED && level instanceof MachineDispatch.Order owner
                && owner.auramchronos$order() instanceof MachineEngine engine ? engine : null;
    }

    public static Map<String, Long> status(Level level) {
        var engine = engine(level);
        if (engine == null) return Map.of();
        var counts = new java.util.LinkedHashMap<>(engine.counts());
        counts.put("enabled", engine.enabled ? 1L : 0L);
        return counts;
    }

    public static void enable(Level level, boolean enabled) {
        var engine = engine(level);
        if (engine != null) {
            engine.enabled = enabled;
            engine.reset();
        }
    }

    public static void reload(Level level) {
        var engine = engine(level);
        if (engine != null) engine.reset();
    }

    private boolean eligible(long chunk) {
        if (!world.shouldTickBlocksAt(chunk) || !world.areEntitiesLoaded(chunk)) return false;
        LevelChunk loaded = world.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
        return loaded != null && loaded.getFullStatus().isOrAfter(FullChunkStatus.BLOCK_TICKING);
    }

    public Iterator<TickingBlockEntity> begin() {
        if (!enabled) return iterator();
        var border = world.getWorldBorder();
        if (border.getStatus() != BorderStatus.STATIONARY || centerX != border.getCenterX()
                || centerZ != border.getCenterZ() || diameter != border.getSize()) {
            reset();
            centerX = border.getCenterX();
            centerZ = border.getCenterZ();
            diameter = border.getSize();
        }
        return dispatch(this::eligible);
    }

    public static boolean transition(BlockEntity entity, Level level, BlockPos pos, BlockState state) {
        if (!(entity instanceof Machine machine)) return false;
        var engine = engine(level);
        if (engine == null || !engine.enabled || !(engine.current() instanceof MachineDispatch.Grouped wrapper)
                || wrapper.auramchronos$subject() != entity || entity.getLevel() != level || entity.isRemoved()
                || level.getWorldBorder().getStatus() != BorderStatus.STATIONARY
                || engine.sable && Plots.contains(level, pos)) return false;
        var interval = machine.auramchronos$transition(engine.world, pos, state);
        if (interval == null) return false;
        if (interval != Interval.Rest.NEXT_TURN && engine.enabled && !entity.isRemoved()
                && wrapper.auramchronos$subject() == entity && entity.getBlockState() == state) {
            var handle = engine.schedule(ChunkPos.asLong(pos), interval);
            machine.auramchronos$interval(handle);
            handle.onRelease(() -> {
                if (machine.auramchronos$interval() == handle) machine.auramchronos$interval(null);
            });
            machine.auramchronos$subscribe(handle);
        }
        return true;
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

    public static void change(Object target) {
        if (INSTALLED && target instanceof Access access) {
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

    public static void watch(Level world, BlockPos pos, Interval.Handle handle) {
        var engine = engine(world);
        long key = pos.asLong();
        var listeners = engine.blocks.computeIfAbsent(key, ignored -> new HashSet<>());
        if (listeners.add(handle)) handle.onRelease(() -> {
            listeners.remove(handle);
            if (listeners.isEmpty()) engine.blocks.remove(key);
        });
    }

    public static void edited(Level world, BlockPos pos) {
        var engine = engine(world);
        if (engine == null || engine.blocks.isEmpty()) return;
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
