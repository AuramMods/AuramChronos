package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ShulkerBoxBlockEntity.class)
abstract class ChronosShulkerProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, ShulkerBoxBlockEntity box, CallbackInfo info) {
        ChronosWorkshop.entered(box);
        EngineReplay.visit(box, true);
    }

    @Inject(method = "moveCollidedEntities", at = @At("HEAD"))
    private void chronosSmoke$sweep(CallbackInfo info) {
        EngineReplay.effect((ShulkerBoxBlockEntity) (Object) this, "sweep");
    }

    @Inject(method = "doNeighborUpdates", at = @At("HEAD"))
    private static void chronosSmoke$neighbors(Level world, BlockPos pos, BlockState state, CallbackInfo info) {
        if (world instanceof net.minecraft.server.level.ServerLevel && ChronosLab.engine() != null)
            EngineReplay.effect(world.getBlockEntity(pos), "neighbors");
    }
}
