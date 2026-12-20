package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "art.arcane.auram.vapor.VaporDemonstrators", remap = false)
abstract class ChronosVaporProbe {
    @Inject(method = "furnace", at = @At("HEAD"))
    private static void chronosSmoke$vapor(ServerLevel world, BlockPos pos, BlockState state, boolean active, CallbackInfo info) {
        EngineReplay.vapor(pos, active);
    }
}
