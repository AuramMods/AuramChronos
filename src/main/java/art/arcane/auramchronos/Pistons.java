package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraftforge.fml.ModList;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Pistons implements Machines.Fields<PistonMovingBlockEntity, Float, Pistons.Stroke> {
    public record Stroke(float sweep, int untilPlacement) {}
    public interface Motion {
        float auramchronos$progress();
        void auramchronos$push(float sweep);
    }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("sweep", Direction.BOTH, Scope.NEIGHBOR)), Set.of("collision", "save", "short-pulse"),
            Set.of(Effect.WRITE_COUNTER, Effect.EVENT, Effect.SIGNAL), Set.of(Wake.INPUT, Wake.DEADLINE, Wake.REMOVE),
            Set.of(Stop.COMPLETION, Stop.CALLBACK));

    private final MethodHandle moved;
    private final boolean missingHook;

    private Pistons(MethodHandle moved, boolean missingHook) {
        this.moved = moved;
        this.missingHook = missingHook;
    }

    static Stroke plan(float progress) {
        if (progress >= 1) return new Stroke(1, 0);
        float sweep = progress + 0.5F;
        return new Stroke(sweep, sweep >= 1 ? 1 : 2);
    }

    static void register(Machines machines) {
        MethodHandle moved = null;
        boolean moonlight = ModList.get().isLoaded("moonlight");
        if (moonlight) {
            try {
                moved = MethodHandles.publicLookup().findVirtual(PistonMovingBlockEntity.class, "tickMovedBlock",
                        MethodType.methodType(void.class, Level.class, BlockPos.class));
            } catch (ReflectiveOperationException unsupported) {
                moved = null;
            }
        }
        machines.register(SCHEMA, Machines.block("minecraft:moving_piston"), Machines.Source.ADAPTED,
                new Family<>("piston", Float.class, Stroke.class, TRAITS, Pistons::plan), new Pistons(moved, moonlight && moved == null));
    }

    public Class<PistonMovingBlockEntity> type() { return PistonMovingBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public String reject(PistonMovingBlockEntity live) { return missingHook ? "moonlight-motion-hook" : null; }
    public Float read(PistonMovingBlockEntity live) { return ((Motion) live).auramchronos$progress(); }

    private void push(PistonMovingBlockEntity live, float sweep) {
        ((Motion) live).auramchronos$push(sweep);
        if (moved == null) return;
        try {
            moved.invokeExact(live, live.getLevel(), live.getBlockPos());
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    public Interval commit(PistonMovingBlockEntity live, Stroke stroke) {
        if (stroke.untilPlacement == 0) {
            PistonMovingBlockEntity.tick(live.getLevel(), live.getBlockPos(), live.getBlockState(), live);
            return Interval.Rest.NEXT_TURN;
        }
        push(live, stroke.sweep);
        if (stroke.untilPlacement == 1 || read(live) != stroke.sweep) return Interval.Rest.NEXT_TURN;
        return new Interval.Ordered(stroke.untilPlacement, () -> push(live, stroke.sweep + 0.5F));
    }
}
