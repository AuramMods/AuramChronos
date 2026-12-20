package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonMovingBlockEntity.class)
abstract class ChronosPistonProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, PistonMovingBlockEntity live, CallbackInfo info) {
        EngineReplay.visit(live, true);
        if (live.getProgress(1) >= 1) EngineReplay.effect(live, "placement");
    }

    @Inject(method = "moveCollidedEntities", at = @At("HEAD"))
    private static void chronosSmoke$push(Level world, BlockPos pos, float sweep, PistonMovingBlockEntity live, CallbackInfo info) {
        EngineReplay.effect(live, "collision");
    }

    @Inject(method = "moveStuckEntities", at = @At("HEAD"))
    private static void chronosSmoke$sticky(Level world, BlockPos pos, float sweep, PistonMovingBlockEntity live, CallbackInfo info) {
        EngineReplay.effect(live, "sticky");
    }
}
