package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import static art.arcane.auramchronos.Chronos.*;
import static art.arcane.auramchronos.api.Operations.*;

public final class MachineReads {
    private record Read<Machine extends BlockEntity, Input>(Class<Machine> type, Block block,
            Function<Machine, Input> read) implements Binding<Machine, Input, Boolean> {
        public String reject(Machine machine) {
            return machine.isRemoved() || !machine.getBlockState().is(block) ? "machine" : null;
        }
        public Input capture(Machine machine) { return read.apply(machine); }
        public boolean valid(Machine machine, Input input, Boolean same) { return same; }
        public void apply(Machine machine, Boolean same) {}
    }

    public interface Bottles {
        Flags auramchronos$bottleFlags();
    }

    public record Flags(int current, int previous) {
        boolean same() { return current == previous; }
        private static int mask(boolean left, boolean center, boolean right) {
            return (left ? 1 : 0) | (center ? 2 : 0) | (right ? 4 : 0);
        }
        public static Flags read(boolean left, boolean center, boolean right, boolean[] last) {
            return new Flags(mask(left, center, right),
                    last == null || last.length != 3 ? -1 : mask(last[0], last[1], last[2]));
        }
    }

    private final Chronos runtime;
    private final Operations catalog;
    private final Bound<HopperBlockEntity, VoxelShape, Boolean> pickup;
    private final Bound<BrewingStandBlockEntity, Flags, Boolean> bottles;
    private static final class Aperture {
        static final AABB[] BOXES = Hopper.SUCK.toAabbs().toArray(AABB[]::new);
    }

    MachineReads(Chronos runtime, Operations catalog) {
        this.runtime = runtime;
        this.catalog = catalog;
        pickup = register("hopper", "pickup-shape", VoxelShape.class,
                new Read<>(HopperBlockEntity.class, Blocks.HOPPER, HopperBlockEntity::getSuckShape), shape -> shape == Hopper.SUCK);
        bottles = register("brewing_stand", "bottle-flags", Flags.class,
                new Read<>(BrewingStandBlockEntity.class, Blocks.BREWING_STAND, stand -> ((Bottles) stand).auramchronos$bottleFlags()), Flags::same);
    }

    private <Machine extends BlockEntity, Input> Bound<Machine, Input, Boolean> register(String target, String name,
            Class<Input> type, Read<Machine, Input> read, Behavior<Input, Boolean> match) {
        var traits = new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port(name, Direction.READ, Scope.LOCAL)),
                Set.of("native ticker"), Set.of(), Set.of(Wake.INPUT, Wake.REMOVE), Set.of(Stop.CALLBACK, Stop.CONFLICT));
        return catalog.register(1, new Key(Kind.MACHINE, "minecraft:" + target, name),
                new Family<>(name, type, Boolean.class, traits, match), traits, read, traits::equals);
    }

    private <Machine extends BlockEntity, Input> boolean matches(Bound<Machine, Input, Boolean> read, Machine machine) {
        if (!catalog.active(read) || read.inspect(machine) != null) return false;
        var input = read.binding().capture(machine);
        return read.binding().valid(machine, input, read.compute(input));
    }

    public List<ItemEntity> pickup(Level world, HopperBlockEntity hopper) {
        long start = runtime.capturing() ? System.nanoTime() : 0;
        var mode = runtime.mode(Site.PICKUP);
        boolean eligible = hopper.getLevel() == world && matches(pickup, hopper);
        List<ItemEntity> items = null;
        String reason = "native";
        if (eligible && mode == Mode.APPLY) {
            for (var local : Aperture.BOXES) {
                var box = local.move(hopper.getLevelX() - .5, hopper.getLevelY() - .5, hopper.getLevelZ() - .5);
                var hits = world.getEntitiesOfClass(ItemEntity.class, box, EntitySelector.ENTITY_STILL_ALIVE);
                if (hits.isEmpty()) continue;
                if (items == null) items = new ArrayList<>(hits.size());
                items.addAll(hits);
            }
            if (items == null) items = List.of();
            reason = items.isEmpty() ? "reused-empty" : "reused-occupied";
        } else if (eligible && mode == Mode.SHADOW) {
            reason = hopper.getSuckShape().toAabbs().equals(List.of(Aperture.BOXES)) ? "matched" : "mismatch";
        }
        if (start != 0) runtime.record(world, hopper.getBlockPos(), hopper, Site.PICKUP, start, System.nanoTime(),
                1, "pickup-shape", items == null ? null : Integer.toString(items.size()), reason);
        if (reason.equals("mismatch")) runtime.disable(Site.PICKUP);
        return items;
    }

    public boolean reuseBottles(BrewingStandBlockEntity stand, boolean[] previous, boolean[] nativeBits) {
        long start = runtime.capturing() ? System.nanoTime() : 0;
        boolean same = matches(bottles, stand);
        boolean reuse = same && runtime.mode(Site.BOTTLES) == Mode.APPLY;
        if (start != 0 || runtime.mode(Site.BOTTLES) == Mode.SHADOW) {
            String reason = reuse ? "reused" : same ? "native" : "changed";
            if (runtime.mode(Site.BOTTLES) == Mode.SHADOW && same != java.util.Arrays.equals(previous, nativeBits))
                reason = "mismatch";
            if (start != 0) runtime.record(stand.getLevel(), stand.getBlockPos(), stand, Site.BOTTLES, start, System.nanoTime(),
                    1, "bottle-flags", null, reason);
            if (reason.equals("mismatch")) runtime.disable(Site.BOTTLES);
        }
        return reuse;
    }

    public boolean applyingBottles() { return runtime.mode(Site.BOTTLES) == Mode.APPLY; }
}
