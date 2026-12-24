package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/** What other mods change about the rules a worker relies on. */
final class Compat {
    private static final MethodHandle CLIMBS = find("art.arcane.adapt.mod.fidelity.mob.ModNavigationPort", "climbs", Mob.class);
    private static final MethodHandle FOLDED = find("dev.cubism.seam.PlanetInteraction", "foldedTarget", Level.class, BlockPos.class);
    private static final MethodHandle PLANET = find("dev.cubism.network.PlanetLayouts", "of", Level.class);

    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            for (var method : type.getMethods()) if (method.getName().equals("insertItem") || method.getName().equals("fill")) {
                var owner = method.getDeclaringClass();
                if (owner != InvWrapper.class && owner != SidedInvWrapper.class && owner != ItemStackHandler.class && owner != FluidTank.class) return false;
            }
            return true;
        }
    };

    private Compat() {}

    /** Whether a full slot next door is certain to refuse more. A voiding drawer looks full and still takes everything. */
    static boolean plain(Object handler) { return PLAIN.get(handler.getClass()); }

    private static MethodHandle find(String owner, String name, Class<?>... arguments) {
        try {
            return MethodHandles.publicLookup().unreflect(Class.forName(owner).getMethod(name, arguments));
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    static boolean climbs(Mob mob) {
        if (CLIMBS == null) return false;
        try {
            return (boolean) CLIMBS.invoke(mob);
        } catch (Throwable problem) {
            throw new IllegalStateException(problem);
        }
    }

    /** Near the edge of a folded world, blocks beyond it belong to another face. */
    static boolean folded(ServerLevel world, BlockPos center, int radius) {
        if (FOLDED == null || !planet(world)) return false;
        try {
            for (int corner = 0; corner < 4; corner++)
                if (FOLDED.invoke((Level) world, center.offset((corner & 1) == 0 ? -radius : radius, -radius, (corner & 2) == 0 ? -radius : radius)) != null) return true;
            return false;
        } catch (Throwable problem) {
            throw new IllegalStateException(problem);
        }
    }

    static boolean planet(ServerLevel world) {
        if (PLANET == null) return false;
        try {
            return (Object) PLANET.invoke((Level) world) != null;
        } catch (Throwable problem) {
            throw new IllegalStateException(problem);
        }
    }
}
