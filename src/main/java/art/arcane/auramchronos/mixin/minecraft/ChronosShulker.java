package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.VanillaMachines;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import art.arcane.auramchronos.TickOrder;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ShulkerBoxBlockEntity.class)
abstract class ChronosShulker implements IdleTickers.Lid, MachineDispatch.Sleeper, VanillaMachines.Box {
    @Shadow private ShulkerBoxBlockEntity.AnimationStatus animationStatus;
    @Shadow private float progressOld;
    @Shadow private float progress;
    @Shadow private void moveCollidedEntities(Level world, BlockPos pos, BlockState state) { throw new AssertionError(); }
    @Shadow private static void doNeighborUpdates(Level world, BlockPos pos, BlockState state) { throw new AssertionError(); }
    @Unique private final TickOrder.Wake auramchronos$lid = MachineDispatch.sleeper(false);

    @Override public IdleTickers.State auramchronos$lidState() {
        return IdleTickers.lid(animationStatus, progressOld, progress);
    }

    @Override public TickOrder.Wake auramchronos$ticket() { return auramchronos$lid; }

    @Override public VanillaMachines.Lid auramchronos$lid() {
        return new VanillaMachines.Lid(animationStatus, progress);
    }

    @Override public Interval auramchronos$move(VanillaMachines.Motion motion) {
        var box = (ShulkerBoxBlockEntity) (Object) this;
        var state = box.getBlockState();
        progressOld = progress;
        progress = motion.progress();
        animationStatus = motion.status();
        if (motion.notifyNeighbors()) doNeighborUpdates(box.getLevel(), box.getBlockPos(), state);
        if (motion.push()) moveCollidedEntities(box.getLevel(), box.getBlockPos(), state);
        return progressOld == progress && (animationStatus == ShulkerBoxBlockEntity.AnimationStatus.CLOSED
                || animationStatus == ShulkerBoxBlockEntity.AnimationStatus.OPENED) ? Interval.Rest.UNTIL_INPUT : Interval.Rest.NEXT_TURN;
    }

    @Inject(method = "triggerEvent", at = @At("HEAD"))
    private void auramchronos$openCount(int event, int value, CallbackInfoReturnable<Boolean> info) {
        if (event == ShulkerBoxBlockEntity.EVENT_SET_OPEN_COUNT) MachineEngine.change(this);
        if (auramchronos$lid != null && event == ShulkerBoxBlockEntity.EVENT_SET_OPEN_COUNT)
            auramchronos$lid.inputChanged();
    }
}
