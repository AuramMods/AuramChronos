package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Pistons;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PistonMovingBlockEntity.class)
abstract class ChronosPiston implements Pistons.Motion {
    @Shadow private float progress;
    @Shadow private float progressO;
    @Shadow private long lastTicked;
    @Shadow private BlockState movedState;
    @Shadow private static void moveCollidedEntities(Level world, BlockPos pos, float sweep, PistonMovingBlockEntity live) { throw new AssertionError(); }
    @Shadow private static void moveStuckEntities(Level world, BlockPos pos, float sweep, PistonMovingBlockEntity live) { throw new AssertionError(); }

    @Inject(method = "tick", at = @At("HEAD"))
    private static void auramchronos$extra(Level world, BlockPos pos, BlockState state, PistonMovingBlockEntity live, CallbackInfo info) {
        Inputs.change(live);
    }

    @Inject(method = "finalTick", at = @At("HEAD"))
    private void auramchronos$shortPulse(CallbackInfo info) { Inputs.change(this); }

    public float auramchronos$progress() { return progress; }

    public void auramchronos$push(float sweep) {
        var live = (PistonMovingBlockEntity) (Object) this;
        var world = live.getLevel();
        var pos = live.getBlockPos();
        lastTicked = world.getGameTime();
        progressO = progress;
        moveCollidedEntities(world, pos, sweep, live);
        if (movedState.is(Blocks.HONEY_BLOCK)) moveStuckEntities(world, pos, sweep, live);
        progress = Math.min(1, sweep);
    }
}
