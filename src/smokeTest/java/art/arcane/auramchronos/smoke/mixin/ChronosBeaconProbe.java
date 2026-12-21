package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BeaconBlockEntity.class)
abstract class ChronosBeaconProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, BeaconBlockEntity live, CallbackInfo info) {
        if (!world.isClientSide) EngineReplay.visit(live, true);
    }
    @Inject(method = "updateBase", at = @At("HEAD"))
    private static void chronosSmoke$base(Level world, int east, int height, int south, CallbackInfoReturnable<Integer> info) {
        EngineReplay.beaconEffect(world, new BlockPos(east, height, south), "base");
    }
    @Inject(method = "applyEffects", at = @At("HEAD"))
    private static void chronosSmoke$effects(Level world, BlockPos pos, int levels, MobEffect first, MobEffect second, CallbackInfo info) {
        EngineReplay.beaconEffect(world, pos, "effects");
    }
    @Inject(method = "playSound", at = @At("HEAD"))
    private static void chronosSmoke$sounds(Level world, BlockPos pos, SoundEvent sound, CallbackInfo info) {
        EngineReplay.beaconEffect(world, pos, "sounds");
    }
}
