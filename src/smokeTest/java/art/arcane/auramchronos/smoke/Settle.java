package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.api.PredictionLane;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.function.BooleanSupplier;

/** Lets a fixture collect worker answers inside one turn, which gameplay never does. */
final class Settle {
    private Settle() {}

    private static PredictionLane lane(ServerLevel world) {
        try {
            var owner = Chronos.class.getDeclaredMethod("owner", MinecraftServer.class);
            owner.setAccessible(true);
            var runtime = owner.invoke(null, world.getServer());
            var lane = Chronos.class.getDeclaredMethod("lane");
            lane.setAccessible(true);
            return runtime == null ? null : (PredictionLane) lane.invoke(runtime);
        } catch (ReflectiveOperationException problem) {
            throw new AssertionError(problem);
        }
    }

    static void all(ServerLevel world) {
        var lane = lane(world);
        if (lane != null && lane.limits().workers() > 0) until(world, () -> lane.backlog().waiting() + lane.backlog().out() == 0);
    }

    static void until(ServerLevel world, BooleanSupplier done) {
        if (done.getAsBoolean()) return;
        var lane = lane(world);
        // The lane reads only so much per turn, so each wait counts as another one.
        int turn = world.getServer().getTickCount();
        for (long end = System.nanoTime() + 5_000_000_000L; !done.getAsBoolean();) {
            if (System.nanoTime() > end) throw new AssertionError("No answer: " + lane.backlog());
            lane.land(++turn, 1_000_000_000);
            Thread.yield();
        }
    }
}
