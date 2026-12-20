package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.VanillaMachines;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ShulkerBoxBlockEntity.class)
abstract class ChronosShulker implements VanillaMachines.Box {
    @Shadow private ShulkerBoxBlockEntity.AnimationStatus animationStatus;
    @Shadow private float progressOld;
    @Shadow private float progress;
    @Shadow private void moveCollidedEntities(Level world, BlockPos pos, BlockState state) { throw new AssertionError(); }
    @Shadow private static void doNeighborUpdates(Level world, BlockPos pos, BlockState state) { throw new AssertionError(); }
    @Override public VanillaMachines.Lid auramchronos$lid() {
        return new VanillaMachines.Lid(animationStatus, progress);
    }

    @Override public Interval auramchronos$move(VanillaMachines.Motion motion) {
        var box = (ShulkerBoxBlockEntity) (Object) this;
        var state = box.getBlockState();
        progressOld = progress;
        progress = motion.progress();
        animationStatus = motion.status();
        var path = motion.path();
        if (path == null) return progressOld == progress ? Interval.Rest.UNTIL_INPUT : Interval.Rest.NEXT_TURN;
        if (path.end() == 1) doNeighborUpdates(box.getLevel(), box.getBlockPos(), state);
        if (motion.push()) moveCollidedEntities(box.getLevel(), box.getBlockPos(), state);
        if (path.end() <= 2 || animationStatus != motion.status() || progress != motion.progress()) return Interval.Rest.NEXT_TURN;
        if (motion.push()) return new Interval.Ordered(path.end() - 1, () -> {
            progressOld = progress;
            progress += 0.1F;
            moveCollidedEntities(box.getLevel(), box.getBlockPos(), state);
        });
        return new Interval.Running(path.end() - 1, (from, through) -> {
            progressOld = path.at(through);
            progress = path.at(through + 1);
        }, ignored -> {});
    }

    @Inject(method = "getProgress", at = @At("HEAD"))
    private void auramchronos$observe(float partial, CallbackInfoReturnable<Float> info) { Inputs.observe(this); }

    @Inject(method = "tick", at = @At("HEAD"))
    private static void auramchronos$extra(Level world, BlockPos pos, BlockState state, ShulkerBoxBlockEntity box, CallbackInfo info) {
        Inputs.change(box);
    }

    @Inject(method = "triggerEvent", at = @At("HEAD"))
    private void auramchronos$openCount(int event, int value, CallbackInfoReturnable<Boolean> info) {
        if (event == ShulkerBoxBlockEntity.EVENT_SET_OPEN_COUNT) Inputs.change(this);
    }
}
