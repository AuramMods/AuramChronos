package art.arcane.auramchronos.smoke;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import java.util.IdentityHashMap;

public final class BarrelScan {
    public static final boolean ENABLED = Boolean.getBoolean("lab.barrelScan");
    record Counts(int calls, int full, int direct) {}
    private final IdentityHashMap<BlockEntity, Container> outputs = new IdentityHashMap<>();
    private boolean direct;
    private int calls, full, loops;

    void register(BlockEntity hopper, Container output) {
        if (hopper.getClass() != HopperBlockEntity.class || output.getClass() != BarrelBlockEntity.class
                || output instanceof WorldlyContainer) throw new AssertionError("Expected unsided vanilla barrel");
        outputs.put(hopper, output);
    }

    void select(boolean enabled) { direct = enabled; }
    void clear() {
        outputs.clear();
        direct = false;
        reset();
    }
    void reset() { calls = full = loops = 0; }
    Counts counts() { return new Counts(calls, full, loops); }

    public static boolean check(Level level, HopperBlockEntity hopper, Container output, Direction side,
                                Operation<Boolean> original) {
        if (ENABLED && level instanceof ServerLevel world && world.getServer().isSameThread()) {
            var workshop = ChronosLab.workshop();
            if (workshop != null && workshop.barrels.outputs.get(hopper) == output) {
                var probe = workshop.barrels;
                probe.calls++;
                boolean result;
                if (probe.direct) {
                    probe.loops++;
                    result = full(output);
                } else result = original.call(output, side);
                if (result) probe.full++;
                return result;
            }
        }
        return original.call(output, side);
    }

    private static boolean full(Container output) {
        int size = output.getContainerSize();
        for (int slot = 0; slot < size; slot++) {
            var stack = output.getItem(slot);
            if (stack.getCount() < stack.getMaxStackSize()) return false;
        }
        return true;
    }
}
