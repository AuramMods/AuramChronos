package art.arcane.auramchronos.mixin.minecraft;

import net.minecraftforge.server.timings.TimeTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = TimeTracker.class, remap = false)
public interface ChronosTimings {
    @Accessor("enabled") boolean auramchronos$tracking();
}
