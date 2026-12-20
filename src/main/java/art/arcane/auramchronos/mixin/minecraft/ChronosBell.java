package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Bells;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(BellBlockEntity.class)
abstract class ChronosBell implements Bells.Gong {
    @Shadow public boolean shaking;
    @Shadow public int ticks;
    @Shadow private int resonationTicks;
    @Shadow private boolean resonating;
    @Shadow private List<LivingEntity> nearbyEntities;
    @Shadow private static boolean areRaidersNearby(BlockPos pos, List<LivingEntity> entities) { throw new AssertionError(); }
    @Shadow private static void makeRaidersGlow(Level world, BlockPos pos, List<LivingEntity> entities) { throw new AssertionError(); }

    @Inject(method = "onHit", at = @At("HEAD"))
    private void auramchronos$hit(CallbackInfo info) { Inputs.change(this); }

    @Inject(method = "triggerEvent", at = @At("HEAD"))
    private void auramchronos$ring(int event, int data, CallbackInfoReturnable<Boolean> info) {
        if (event == 1) Inputs.change(this);
    }

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void auramchronos$extra(Level level, BlockPos pos, BlockState state, BellBlockEntity bell, CallbackInfo info) {
        Inputs.change(bell);
    }

    @Override public Bells.Ring auramchronos$ring() { return new Bells.Ring(ticks, shaking, resonationTicks, resonating); }
    @Override public List<LivingEntity> auramchronos$heard() { return nearbyEntities; }
    @Override public void auramchronos$resonate(int elapsed) { if (resonating) resonationTicks += elapsed; }

    @Override public void auramchronos$strike(Bells.Strike strike) {
        var bell = (BellBlockEntity) (Object) this;
        var pos = bell.getBlockPos();
        ticks = strike.age();
        shaking = strike.shaking();
        if (strike.listen() && areRaidersNearby(pos, nearbyEntities)) {
            resonating = true;
            bell.getLevel().playSound(null, pos, SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 1, 1);
        }
        if (!resonating) return;
        if (resonationTicks < 40) resonationTicks++;
        else {
            makeRaidersGlow(bell.getLevel(), pos, nearbyEntities);
            resonating = false;
        }
    }
}
