package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ComparatorBlock.class)
abstract class ChronosSignalProbe {
    @Inject(method = {"calculateOutputSignal", "shouldTurnOn"}, at = @At("HEAD"))
    private void chronosSmoke$compare(Level world, BlockPos pos, BlockState state, CallbackInfoReturnable<?> info) {
        if (world instanceof ServerLevel server) EngineReplay.selected(server, pos, true);
    }
}

@Mixin(DispenserBlock.class)
abstract class ChronosTriggerProbe {
    @Inject(method = "neighborChanged", at = @At("HEAD"))
    private void chronosSmoke$edge(BlockState state, Level world, BlockPos pos, Block neighbor, BlockPos from,
                                   boolean moving, CallbackInfo info) {
        if (world instanceof ServerLevel server) EngineReplay.selected(server, pos, true);
    }
}

@Mixin(ChiseledBookShelfBlockEntity.class)
abstract class ChronosShelfProbe {
    @Inject(method = "updateState", at = @At("HEAD"))
    private void chronosSmoke$books(CallbackInfo info) {
        var live = (ChiseledBookShelfBlockEntity) (Object) this;
        if (live.getLevel() instanceof ServerLevel server) EngineReplay.selected(server, live.getBlockPos(), true);
    }
}
