package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Spawners;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BaseSpawner.class)
abstract class ChronosSpawner implements Spawners.Clockwork {
    @Shadow private int spawnDelay;
    @Shadow private int requiredPlayerRange;
    @Override public int auramchronos$range() { return requiredPlayerRange; }
    @Override public int auramchronos$delay() { return spawnDelay; }
    @Override public void auramchronos$count() { spawnDelay--; }
    @Override @Invoker("isNearPlayer") public abstract boolean auramchronos$activate(Level world, BlockPos pos);

    @Inject(method = {"load", "setEntityId", "serverTick"}, at = @At("HEAD"))
    private void auramchronos$edit(CallbackInfo info) { Inputs.change(((BaseSpawner) (Object) this).getSpawnerBlockEntity()); }
}
