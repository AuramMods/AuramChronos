package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(BeehiveBlockEntity.class)
abstract class ChronosHiveProbe {
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, BeehiveBlockEntity live, CallbackInfo info) {
        EngineReplay.visit(live, true);
    }
    @Inject(method = "tickOccupants", at = @At("HEAD"))
    private static void chronosSmoke$scan(Level world, BlockPos pos, BlockState state, List<?> bees, BlockPos flower, CallbackInfo info) {
        EngineReplay.effect(world.getBlockEntity(pos), "scan");
    }
}
