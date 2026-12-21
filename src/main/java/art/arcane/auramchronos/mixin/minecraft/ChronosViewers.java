package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Viewers;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ContainerOpenersCounter.class)
abstract class ChronosViewers implements Viewers.Counter {
    @Shadow private int openCount;
    @Shadow protected abstract void onOpen(Level world, BlockPos pos, BlockState state);
    @Shadow protected abstract void onClose(Level world, BlockPos pos, BlockState state);
    @Shadow protected abstract void openerCountChanged(Level world, BlockPos pos, BlockState state, int before, int present);
    @Shadow private static void scheduleRecheck(Level world, BlockPos pos, BlockState state) { throw new AssertionError(); }

    @Inject(method = "recheckOpeners", at = @At(value = "FIELD", ordinal = 0,
            target = "Lnet/minecraft/world/level/block/entity/ContainerOpenersCounter;openCount:I"), cancellable = true)
    private void auramchronos$viewers(Level world, BlockPos pos, BlockState state, CallbackInfo info, @Local int present) {
        if (MachineEngine.INSTALLED && Viewers.recheck(world, pos, state, openCount, present, this)) info.cancel();
    }

    @Override public void auramchronos$reconcile(Viewers.Check check, Viewers.Edge edge) {
        var world = check.world();
        var pos = check.pos();
        var state = check.state();
        int present = check.counts().present();
        if (edge == Viewers.Edge.OPEN) {
            onOpen(world, pos, state);
            world.gameEvent((Entity) null, GameEvent.CONTAINER_OPEN, pos);
        } else if (edge == Viewers.Edge.CLOSE) {
            onClose(world, pos, state);
            world.gameEvent((Entity) null, GameEvent.CONTAINER_CLOSE, pos);
        }
        if (edge != Viewers.Edge.STABLE) openCount = present;
        openerCountChanged(world, pos, state, check.counts().before(), present);
        if (present > 0) scheduleRecheck(world, pos, state);
    }
}
