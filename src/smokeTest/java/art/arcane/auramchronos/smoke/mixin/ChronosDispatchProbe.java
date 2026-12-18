package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.RangeReplay;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
abstract class ChronosDispatchProbe implements ChronosWorkshop.WrapperProbe {
    @Shadow private TickingBlockEntity ticker;

    @Override public void chronosSmoke$outerVisit() {
        if (ticker instanceof ChronosWorkshop.BoundProbe probe) ChronosWorkshop.outer(probe.chronosSmoke$machine());
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void chronosSmoke$visit(CallbackInfo info) {
        if (RangeReplay.PROBE && ChronosLab.range() != null) ChronosLab.range().visit(this, true);
        if (ChronosWorkshop.DISPATCH && ticker instanceof ChronosWorkshop.BoundProbe probe)
            ChronosWorkshop.dispatch(probe.chronosSmoke$machine(), false);
    }
}
