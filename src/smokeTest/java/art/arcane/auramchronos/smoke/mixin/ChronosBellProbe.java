package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(BellBlockEntity.class)
abstract class ChronosBellProbe {
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, BellBlockEntity bell, CallbackInfo info) {
        EngineReplay.visit(bell, true);
    }

    @Inject(method = "areRaidersNearby", at = @At("HEAD"))
    private static void chronosSmoke$search(BlockPos pos, List<LivingEntity> heard, CallbackInfoReturnable<Boolean> info) {
        EngineReplay.bellSearch(pos);
    }
}
