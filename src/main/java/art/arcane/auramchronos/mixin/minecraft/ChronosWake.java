package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Lookups;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.nbt.CompoundTag;

@Mixin(BlockEntity.class)
abstract class ChronosWake implements MachineEngine.Access, MachineEngine.Input, Lookups.Owner {
    @Unique private Lookups.Desk auramchronos$lookups;
    @Override public Lookups.Desk auramchronos$lookups() {
        if (auramchronos$lookups == null) auramchronos$lookups = new Lookups.Desk();
        return auramchronos$lookups;
    }
    @Unique private Interval.Handle auramchronos$handle;
    @Unique private long auramchronos$revision;
    @Unique private static final java.util.concurrent.atomic.AtomicLong auramchronos$lifetimes = new java.util.concurrent.atomic.AtomicLong();
    @Unique private long auramchronos$lifetime;
    @Unique private Inputs.Changes auramchronos$changes;

    @Override public Interval.Handle auramchronos$interval() { return auramchronos$handle; }
    @Override public void auramchronos$interval(Interval.Handle handle) { auramchronos$handle = handle; }
    @Override public long auramchronos$revision() { return auramchronos$revision; }
    @Override public long auramchronos$lifetime() {
        if (auramchronos$lifetime == 0) auramchronos$lifetime = auramchronos$lifetimes.incrementAndGet();
        return auramchronos$lifetime;
    }

    @Inject(method = {"setRemoved", "clearRemoved", "setLevel"}, at = @At("RETURN"))
    private void auramchronos$retire(CallbackInfo info) { auramchronos$lifetime = 0; }
    @Override public void auramchronos$edited() {
        auramchronos$revision++;
        if (auramchronos$changes != null) auramchronos$changes.publish();
    }

    @Override public void auramchronos$watch(Interval.Handle handle) {
        if (auramchronos$changes == null) auramchronos$changes = new Inputs.Changes();
        auramchronos$changes.watch(handle);
    }

    @Inject(method = "saveWithoutMetadata", at = @At("HEAD"))
    private void auramchronos$snapshot(CallbackInfoReturnable<CompoundTag> info) { MachineEngine.observe(this); }

    @Inject(method = "setChanged()V", at = @At("HEAD"))
    private void auramchronos$dirty(CallbackInfo info) {
        if (!MachineEngine.INSTALLED) return;
        if (this instanceof VibrationSystem) MachineEngine.dirty(this);
        else MachineEngine.change(this);
    }

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void auramchronos$changed(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.change(this);
    }

    @Inject(method = {"load", "setLevel", "setRemoved", "clearRemoved"}, at = @At("HEAD"))
    private void auramchronos$replaced(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.retire(this);
    }

    @Inject(method = "onChunkUnloaded", at = @At("HEAD"), remap = false)
    private void auramchronos$unload(CallbackInfo info) {
        if (MachineEngine.INSTALLED) MachineEngine.retire(this);
    }
}
