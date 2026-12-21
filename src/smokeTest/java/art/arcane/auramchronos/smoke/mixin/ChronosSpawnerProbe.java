package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpawnerBlockEntity.class)
abstract class ChronosSpawnerProbe {
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, SpawnerBlockEntity live, CallbackInfo info) {
        EngineReplay.visit(live, true);
    }
}

@Mixin(BaseSpawner.class)
abstract class ChronosSpawnLogicProbe {
    @Inject(method = "isNearPlayer", at = @At("HEAD"))
    private void chronosSmoke$players(CallbackInfoReturnable<Boolean> info) {
        EngineReplay.effect(((BaseSpawner) (Object) this).getSpawnerBlockEntity(), "near");
    }
    @Inject(method = "serverTick", at = @At("HEAD"))
    private void chronosSmoke$host(CallbackInfo info) { EngineReplay.effect(((BaseSpawner) (Object) this).getSpawnerBlockEntity(), "host"); }
}

@Pseudo
@Mixin(targets = "dev.shadowsoffire.apotheosis.spawn.spawner.ApothSpawnerTile$SpawnerLogicExt", remap = false)
abstract class ChronosApothSpawnProbe {
    @Inject(method = "m_151311_", at = @At("HEAD"))
    private void chronosSmoke$apoth(CallbackInfo info) { EngineReplay.effect(((BaseSpawner) (Object) this).getSpawnerBlockEntity(), "host"); }
}
