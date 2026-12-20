package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.CampfireWindow;
import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.SectionProbe;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosWorkshopProbe implements ChronosWorkshop.BoundProbe {
    @Shadow @Final private BlockEntity blockEntity;
    @Unique private CampfireWindow chronosSmoke$window;

    @Override public BlockEntity chronosSmoke$machine() { return blockEntity; }

    @Inject(method = "tick", at = @At("HEAD"))
    private void chronosSmoke$predict(CallbackInfo info) {
        art.arcane.auramchronos.smoke.EngineReplay.visit(blockEntity, false);
        if (ChronosWorkshop.DISPATCH) ChronosWorkshop.dispatch(blockEntity, true);
        if (!CampfireWindow.ENABLED || !(blockEntity instanceof CampfireBlockEntity fire)
                || !(fire.getLevel() instanceof ServerLevel world)) return;
        var cost = ChronosWorkshop.cost(world, fire);
        if (cost == null || !CampfireWindow.observing()) return;
        if (chronosSmoke$window == null) chronosSmoke$window = new CampfireWindow();
        cost.predict(chronosSmoke$window, fire);
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void chronosSmoke$finish(CallbackInfo info) {
        if (chronosSmoke$window != null) chronosSmoke$window.finishVisit();
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntityTicker;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    private void chronosSmoke$measure(BlockEntityTicker<?> ticker, Level level, BlockPos pos, BlockState state,
                                   BlockEntity machine, Operation<Void> original) {
        var cost = level instanceof ServerLevel world ? ChronosWorkshop.cost(world, machine) : null;
        if (cost != null && machine instanceof CampfireBlockEntity fire && CampfireWindow.observing())
            cost.verify(chronosSmoke$window, fire, state);
        long start = cost == null ? 0 : System.nanoTime();
        if (SectionProbe.ENABLED && cost != null) {
            var previous = SectionProbe.active();
            SectionProbe.set(cost.sections());
            try {
                original.call(ticker, level, pos, state, machine);
            } finally {
                SectionProbe.set(previous);
            }
        } else original.call(ticker, level, pos, state, machine);
        if (cost != null) cost.add(System.nanoTime() - start);
    }
}
