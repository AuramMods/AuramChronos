package art.arcane.auramchronos.mixin.minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "net.minecraft.world.entity.ai.behavior.AcquirePoi$JitteredLinearRetry")
public interface ChronosRetryAccess {
    @Invoker("isStillValid") boolean auramchronos$valid(long time);
    @Invoker("shouldRetry") boolean auramchronos$due(long time);
}
