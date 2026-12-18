package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosWorkshop;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CampfireBlockEntity.class)
abstract class ChronosCampfireProbe {
    @Inject(method = {"cookTick", "cooldownTick"}, at = @At("HEAD"), require = 2)
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, CampfireBlockEntity fire, CallbackInfo info) {
        ChronosWorkshop.entered(fire);
    }
}
