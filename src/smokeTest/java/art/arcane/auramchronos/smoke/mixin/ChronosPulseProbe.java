package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Queue;

@Mixin(value = LevelTicks.class, priority = 800)
abstract class ChronosPulseProbe {
    @Shadow @Final private Queue<LevelChunkTicks<?>> containersToTick;
    @Shadow @Final private Queue<ScheduledTick<?>> toRunThisTick;

    @WrapMethod(method = "drainContainers")
    private void chronosSmoke$drain(long time, int limit, Operation<Void> original) {
        var replay = ChronosLab.pulses();
        if (replay == null || !replay.measuring(this)) original.call(time, limit);
        else replay.measure(time, limit, containersToTick, toRunThisTick, original);
    }
}
