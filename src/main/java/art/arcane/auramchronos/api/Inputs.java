package art.arcane.auramchronos.api;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.fluids.FluidStack;

import java.util.AbstractList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class Inputs {
    private Inputs() {}
    public static <Live extends BlockEntity> BlockEntityTicker<Live> adapt(BlockEntityTicker<Live> original) {
        return MachineEngine.INSTALLED ? MachineEngine.adapt(original) : original;
    }
    public static void observe(Object machine) { MachineEngine.observe(machine); }
    public static boolean dispatch(Level world, Operations.Key key, Object input) { return MachineEngine.dispatch(world, key, input); }
    public static void change(Object machine) { MachineEngine.change(machine); }
    public static long revision(BlockEntity machine) { return ((MachineEngine.Access) machine).auramchronos$revision(); }
    public static void watch(ItemStack stack, Interval.Handle handle) { MachineEngine.watch(stack, handle); }
    public static void watch(FluidStack stack, Interval.Handle handle) {
        if (stack == FluidStack.EMPTY) return;
        ((MachineEngine.Input) stack).auramchronos$watch(handle);
        if (stack.getTag() instanceof MachineEngine.Input tag) tag.auramchronos$watch(handle);
    }
    public static void watch(BlockEntity machine, Interval.Handle handle) { ((MachineEngine.Input) machine).auramchronos$watch(handle); }
    public static void watch(Level world, BlockPos pos, Interval.Handle handle) { MachineEngine.watch(world, pos, handle); }
    public static void watchColumn(Level world, BlockPos pos, Interval.Handle handle) { MachineEngine.watchColumn(world, pos, handle); }
    public static void watchChunk(ServerLevel world, long chunk, Interval.Handle handle) {
        MachineEngine.watchChunk(world, chunk, handle);
    }
    public static void watchClearDay(Level world, Interval.Handle handle) { MachineEngine.watchClearDay(world, handle); }
    public static void watchArea(Level world, AABB bounds, Class<?> kind, Interval.Handle handle) {
        MachineEngine.watchArea(world, bounds, kind, handle);
    }
    public static void watchPosition(Entity entity, Interval.Handle handle) {
        ((PositionSource) entity).auramchronos$watchPosition(handle);
    }

    public record PlayerRange(BlockPos center, int radius) {
        public PlayerRange { center = center.immutable(); }

        public boolean contains(ServerPlayer player) {
            return player.isAlive() && !player.isSpectator() && (radius < 0 || player.distanceToSqr(
                    center.getX() + .5, center.getY() + .5, center.getZ() + .5) < (double) radius * radius);
        }

        public ServerPlayer first(ServerLevel world) {
            for (var player : world.players()) if (contains(player)) return player;
            return null;
        }

        public void watch(ServerLevel world, Interval.Handle handle) { MachineEngine.watchPlayers(world, this, handle); }
    }

    public interface PositionSource {
        void auramchronos$watchPosition(Interval.Handle handle);
        void auramchronos$positionChanged();
    }

    public interface SectionSource { long auramchronos$writes(); }

    public record Section(long lifetime, long writes) {
        public static Section sample(ServerLevel world, BlockPos center, int radius) {
            if (radius < 0 || radius > 7 || !inside(center.getX(), radius) || !inside(center.getY(), radius)
                    || !inside(center.getZ(), radius) || world.isOutsideBuildHeight(center)) return null;
            var chunk = world.getChunkSource().getChunkNow(center.getX() >> 4, center.getZ() >> 4);
            if (chunk == null) return null;
            var section = chunk.getSection(world.getSectionIndex(center.getY()));
            if (section.getClass() != LevelChunkSection.class) return null;
            return new Section(((art.arcane.auramchronos.Lifetime) section).auramchronos$chronosLifetime(),
                    ((SectionSource) section).auramchronos$writes());
        }
        private static boolean inside(int coordinate, int radius) {
            int local = coordinate & 15;
            return local >= radius && local < 16 - radius;
        }
    }

    public interface Publisher {
        Changes auramchronos$changes();
    }

    public static final class ObservedList<Value> extends AbstractList<Value> {
        private final List<Value> values;
        private final Changes changes;

        public ObservedList(List<Value> values, Changes changes) {
            this.values = values;
            this.changes = changes;
        }

        public int size() { return values.size(); }
        public Value get(int index) { return values.get(index); }
        public Value set(int index, Value value) {
            changes.publish();
            return values.set(index, value);
        }
        public void add(int index, Value value) {
            changes.publish();
            values.add(index, value);
            modCount++;
        }
        public Value remove(int index) {
            changes.publish();
            var removed = values.remove(index);
            modCount++;
            return removed;
        }
    }

    public static final class Changes {
        private final Set<Interval.Handle> subscribers = new LinkedHashSet<>();

        public int size() { return subscribers.size(); }

        public void watch(Interval.Handle handle) {
            if (subscribers.add(handle)) handle.onRelease(() -> subscribers.remove(handle));
        }

        public void publish() {
            if (!subscribers.isEmpty()) List.copyOf(subscribers).forEach(Interval.Handle::invalidate);
        }
    }
}
