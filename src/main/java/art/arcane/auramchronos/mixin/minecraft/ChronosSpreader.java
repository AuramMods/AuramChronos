package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Catalysts;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.world.level.block.SculkSpreader;
import net.minecraft.world.level.block.SculkSpreader.ChargeCursor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(SculkSpreader.class)
abstract class ChronosSpreader implements Catalysts.Population {
    @Shadow private List<ChargeCursor> cursors;
    @Unique private Inputs.Changes auramchronos$changes;

    @Unique private void auramchronos$observeList() {
        if (auramchronos$changes == null) auramchronos$changes = new Inputs.Changes();
        if (!(cursors instanceof Inputs.ObservedList<?>)) cursors = new Inputs.ObservedList<>(cursors, auramchronos$changes);
    }

    public void auramchronos$watch(Interval.Handle handle) {
        auramchronos$observeList();
        auramchronos$changes.watch(handle);
    }

    public List<ChargeCursor> auramchronos$cursors() { return cursors; }
    public void auramchronos$replace(List<ChargeCursor> survivors) { cursors = survivors; }

    @Inject(method = "getCursors", at = @At("HEAD"))
    private void auramchronos$expose(CallbackInfoReturnable<List<ChargeCursor>> info) {
        if (MachineEngine.INSTALLED) auramchronos$observeList();
    }
}

@Mixin(ChargeCursor.class)
abstract class ChronosCharge implements Catalysts.Merge {
    @Shadow abstract void mergeWith(ChargeCursor other);
    public void auramchronos$merge(ChargeCursor other) { mergeWith(other); }
}
