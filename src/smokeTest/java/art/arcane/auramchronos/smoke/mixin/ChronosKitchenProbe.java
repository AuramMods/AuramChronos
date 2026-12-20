package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = {"vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity",
        "vectorwing.farmersdelight.common.block.entity.SkilletBlockEntity",
        "vectorwing.farmersdelight.common.block.entity.StoveBlockEntity"}, remap = false)
abstract class ChronosKitchenProbe {
    @Inject(method = "cookingTick", at = @At("HEAD"))
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, @Coerce BlockEntity owner,
                                             CallbackInfo info) { EngineReplay.visit(owner, true); }
}
