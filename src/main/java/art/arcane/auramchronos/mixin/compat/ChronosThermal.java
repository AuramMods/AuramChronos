package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Thermal;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import cofh.core.util.control.IRedstoneControllableTile;
import cofh.lib.common.inventory.ItemStorageCoFH;
import cofh.lib.util.TimeTracker;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "cofh.core.common.block.EntityBlockCoFH", remap = false)
abstract class ChronosThermalTicker {
    @Shadow @Final protected Class<?> tileClass;

    @Inject(method = "m_142354_", at = @At("RETURN"), cancellable = true)
    private <Live extends BlockEntity> void auramchronos$bind(CallbackInfoReturnable<BlockEntityTicker<Live>> callback) {
        if (MachineEngine.INSTALLED && callback.getReturnValue() != null && Thermal.Station.class.isAssignableFrom(tileClass))
            callback.setReturnValue(Inputs.adapt(callback.getReturnValue()));
    }
}

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.AugmentableBlockEntity", remap = false)
abstract class ChronosThermalParts {
    @Shadow public boolean isActive;

    public boolean auramchronos$active() { return isActive; }
    public void auramchronos$active(boolean value) { isActive = value; }

    @Inject(method = {"onControlUpdate", "updateAugmentState", "handleControlPacket"}, at = @At("HEAD"))
    private void auramchronos$controls(CallbackInfo info) { Inputs.change(this); }
}

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.Reconfigurable4WayBlockEntity", remap = false)
abstract class ChronosThermalTransport {
    @Shadow protected abstract void transferOutput();
    @Shadow protected abstract void transferInput();

    public void auramchronos$transfer() {
        transferOutput();
        transferInput();
    }
}

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.MachineBlockEntity", remap = false)
abstract class ChronosThermal implements Thermal.Station {
    @Shadow protected int process;
    @Shadow protected int processTick;
    @Shadow public boolean wasActive;
    @Shadow protected TimeTracker timeTracker;
    @Shadow protected ItemStorageCoFH chargeSlot;
    @Shadow protected abstract boolean canProcessStart();
    @Shadow protected abstract void processStart();
    @Shadow protected abstract void processFinish();
    @Shadow protected abstract void processOff();
    @Shadow protected abstract void updateActiveState(boolean previous);
    @Shadow protected abstract void chargeEnergy();

    @Override public int auramchronos$remaining() { return process; }
    @Override public int auramchronos$rate() { return processTick; }
    @Override public void auramchronos$advance(int amount) { process -= amount; }
    @Override public boolean auramchronos$charging() { return !chargeSlot.isEmpty(); }
    @Override public long auramchronos$signalDue() {
        return wasActive ? ((Thermal.Stamp) timeTracker).auramchronos$mark() + 40 : Long.MAX_VALUE;
    }
    @Override public boolean auramchronos$start() {
        if (!canProcessStart()) return false;
        processStart();
        return true;
    }
    @Override public void auramchronos$finish() { processFinish(); }
    @Override public void auramchronos$stop() { processOff(); }
    @Override public void auramchronos$update(boolean previous) {
        updateActiveState(previous);
        chargeEnergy();
    }

    @Inject(method = {"getScaledProgress", "getGuiPacket"}, at = @At("HEAD"))
    private void auramchronos$view(CallbackInfoReturnable<?> info) { Inputs.observe(this); }

    @Inject(method = {"tickServer", "onInventoryChanged", "onTankChanged", "resetAttributes", "m_142466_"}, at = @At("HEAD"))
    private void auramchronos$edit(CallbackInfo info) { Inputs.change(this); }
}

@Pseudo
@Mixin(targets = "cofh.lib.util.TimeTracker", remap = false)
abstract class ThermalStamp implements Thermal.Stamp {
    @Shadow private long lastMark;
    @Override public long auramchronos$mark() { return lastMark; }
}

@Pseudo
@Mixin(targets = "cofh.lib.util.Utils", remap = false)
abstract class ChronosThermalClock {
    @Inject(method = "tickTimeConstants", at = @At("RETURN"))
    private static void auramchronos$cadence(CallbackInfo info) {
        if (MachineEngine.INSTALLED) Thermal.pulse();
    }
}

@Pseudo
@Mixin(targets = "cofh.core.util.control.RedstoneControlModule", remap = false)
abstract class ChronosThermalSignal {
    @Shadow protected IRedstoneControllableTile tile;
    @Shadow protected int power;

    @Inject(method = "setPower", at = @At("HEAD"))
    private void auramchronos$signal(int value, CallbackInfo info) {
        if (power != value && tile instanceof Thermal.Station) Inputs.change(tile);
    }
}

@Pseudo
@Mixin(targets = "cofh.lib.common.energy.EnergyStorageCoFH", remap = false)
abstract class ChronosThermalCell implements Thermal.Cell {
    @Shadow protected int energy;
    @Unique private Interval.Handle auramchronos$handle;

    @Override public void auramchronos$bind(Interval.Handle handle) {
        auramchronos$handle = handle;
        handle.onRelease(() -> auramchronos$handle = null);
    }

    @Override public void auramchronos$spend(int amount) { energy -= amount; }

    @Inject(method = {"receiveEnergy", "extractEnergy", "receiveEnergyOverride", "extractEnergyOverride",
            "getEnergyStored", "getStored", "isEmpty", "write", "writeWithParams"}, at = @At("HEAD"))
    private void auramchronos$read(CallbackInfoReturnable<?> info) {
        if (auramchronos$handle != null) auramchronos$handle.observe();
    }

    @Inject(method = {"receiveEnergy", "extractEnergy", "receiveEnergyOverride", "extractEnergyOverride"}, at = @At("RETURN"))
    private void auramchronos$transfer(int requested, boolean simulate, CallbackInfoReturnable<Integer> info) {
        if (auramchronos$handle != null && !simulate && info.getReturnValueI() != 0) auramchronos$handle.invalidate();
    }

    @Inject(method = "writeToBuffer", at = @At("HEAD"))
    private void auramchronos$packet(CallbackInfo info) {
        if (auramchronos$handle != null) auramchronos$handle.observe();
    }

    @Inject(method = {"modify", "readFromBuffer", "setEnergyStored"}, at = @At("HEAD"))
    private void auramchronos$change(CallbackInfo info) {
        if (auramchronos$handle != null) auramchronos$handle.invalidate();
    }

    @Inject(method = {"clear", "setCreative", "setEnabled", "setCapacity", "read", "applyModifiers"}, at = @At("HEAD"))
    private void auramchronos$reset(CallbackInfoReturnable<?> info) {
        if (auramchronos$handle != null) auramchronos$handle.invalidate();
    }
}

@Pseudo
@Mixin(targets = {"cofh.lib.common.inventory.ItemStorageCoFH", "cofh.lib.common.fluid.FluidStorageCoFH"}, remap = false)
abstract class ChronosThermalSlot implements Thermal.Watchable {
    @Unique private Interval.Handle auramchronos$owner;

    @Override public void auramchronos$bind(Interval.Handle handle) {
        auramchronos$owner = handle;
        handle.onRelease(() -> auramchronos$owner = null);
    }

    @Inject(method = {"setItemStack", "setFluidStack", "modify"}, at = @At("HEAD"))
    private void auramchronos$change(CallbackInfo info) {
        if (auramchronos$owner != null) auramchronos$owner.invalidate();
    }

    @Inject(method = {"clear", "read", "setCapacity"}, at = @At("HEAD"))
    private void auramchronos$reset(CallbackInfoReturnable<?> info) {
        if (auramchronos$owner != null) auramchronos$owner.invalidate();
    }
}
