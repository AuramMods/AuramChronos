package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import art.arcane.auramchronos.smoke.EngineThermalReplay;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.MachineBlockEntity", remap = false)
abstract class ChronosThermalProbe implements EngineThermalReplay.Ticks {
    @Unique private int chronosSmoke$nativeTicks;
    @Unique private int chronosSmoke$updates;

    @Override public int chronosSmoke$nativeTicks() { return chronosSmoke$nativeTicks; }
    @Override public int chronosSmoke$updates() { return chronosSmoke$updates; }

    @Inject(method = "tickServer", at = @At("HEAD"))
    private void chronosSmoke$entered(CallbackInfo info) {
        chronosSmoke$nativeTicks++;
        EngineReplay.visit((BlockEntity) (Object) this, true);
    }

    @Inject(method = "updateActiveState", at = @At("HEAD"))
    private void chronosSmoke$updated(boolean previous, CallbackInfo info) { chronosSmoke$updates++; }

    @Inject(method = "canProcessStart", at = @At("HEAD"))
    private void chronosSmoke$checked(CallbackInfoReturnable<Boolean> info) { EngineReplay.effect((BlockEntity) (Object) this, "check"); }

    @Inject(method = "processStart", at = @At("HEAD"))
    private void chronosSmoke$started(CallbackInfo info) { EngineReplay.effect((BlockEntity) (Object) this, "start"); }

    @Inject(method = "processFinish", at = @At("HEAD"))
    private void chronosSmoke$finished(CallbackInfo info) { EngineReplay.effect((BlockEntity) (Object) this, "finish"); }

    @Inject(method = "resolveOutputs", at = @At(value = "FIELD", target = "Lcofh/lib/util/helpers/MathHelper;RANDOM:Lnet/minecraft/util/RandomSource;"))
    private void chronosSmoke$roll(CallbackInfo info) { EngineReplay.effect((BlockEntity) (Object) this, "roll"); }
}

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.AugmentableBlockEntity", remap = false)
abstract class ChronosAugmentProbe implements EngineThermalReplay.Upgrade {
    @Shadow protected abstract boolean attemptAugmentInstall(ItemStack stack);

    @Override public boolean chronosSmoke$install(ItemStack stack) { return attemptAugmentInstall(stack); }
}
