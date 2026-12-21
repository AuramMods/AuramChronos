package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CommandBlock.class)
abstract class ChronosCommandProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private void chronosSmoke$selection(BlockState state, ServerLevel world, BlockPos pos, RandomSource random, CallbackInfo info) {
        EngineReplay.selected(world, pos, true);
    }
}

@Mixin(CommandBlockEntity.class)
abstract class ChronosLinkProbe {
    @Inject(method = "markConditionMet", at = @At("HEAD"))
    private void chronosSmoke$condition(CallbackInfoReturnable<Boolean> info) {
        var live = (CommandBlockEntity) (Object) this;
        if (live.getBlockState().is(Blocks.CHAIN_COMMAND_BLOCK) && live.getLevel() instanceof ServerLevel server)
            EngineReplay.selected(server, live.getBlockPos(), true);
    }
}

@Mixin(BrushableBlockEntity.class)
abstract class ChronosBrushProbe {
    @Inject(method = "brush", at = @At("HEAD"))
    private void chronosSmoke$stroke(CallbackInfoReturnable<Boolean> info) { chronosSmoke$decision(); }
    @Inject(method = "checkReset", at = @At("HEAD"))
    private void chronosSmoke$reset(CallbackInfo info) { chronosSmoke$decision(); }
    private void chronosSmoke$decision() {
        var live = (BrushableBlockEntity) (Object) this;
        if (live.getLevel() instanceof ServerLevel server) EngineReplay.selected(server, live.getBlockPos(), true);
    }
    @Inject(method = "brushingCompleted", at = @At("HEAD"))
    private void chronosSmoke$complete(CallbackInfo info) { EngineReplay.effect((BrushableBlockEntity) (Object) this, "brushingCompleted"); }
}
