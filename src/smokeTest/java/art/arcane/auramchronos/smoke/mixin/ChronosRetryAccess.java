package art.arcane.auramchronos.smoke.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "net.minecraft.world.entity.ai.behavior.AcquirePoi$JitteredLinearRetry")
public interface ChronosRetryAccess {
    @Invoker("isStillValid") boolean chronosSmoke$valid(long time);
    @Invoker("shouldRetry") boolean chronosSmoke$due(long time);
}
