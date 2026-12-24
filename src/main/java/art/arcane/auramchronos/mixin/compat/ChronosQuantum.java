package art.arcane.auramchronos.mixin.compat;

import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.blockentity.misc.ChargerBlockEntity;
import appeng.blockentity.qnb.QuantumBridgeBlockEntity;
import appeng.me.service.helpers.TickTracker;
import appeng.parts.automation.IOBusPart;
import art.arcane.auramchronos.BusPlans;
import art.arcane.auramchronos.Buses;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Quantum;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Networks;
import net.minecraft.nbt.CompoundTag;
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

import java.util.Map;

@Pseudo
@Mixin(targets = "appeng.block.AEBaseEntityBlock", remap = false)
abstract class ChronosGridTicker {
    @Shadow private Class<?> blockEntityClass;
    @Inject(method = "m_142354_", at = @At("RETURN"), cancellable = true)
    private <Live extends BlockEntity> void auramchronos$bind(CallbackInfoReturnable<BlockEntityTicker<Live>> callback) {
        if (MachineEngine.INSTALLED && blockEntityClass == QuantumBridgeBlockEntity.class && callback.getReturnValue() != null)
            callback.setReturnValue(Inputs.adapt(callback.getReturnValue()));
    }
}

@Pseudo
@Mixin(targets = "appeng.blockentity.qnb.QuantumBridgeBlockEntity", remap = false)
abstract class ChronosQuantum implements Quantum.State {
    @Shadow private boolean updateStatus;
    @Override public boolean auramchronos$pending() { return updateStatus; }
    @Override public void auramchronos$clear() { updateStatus = false; }

    @Inject(method = {"onMainNodeStateChanged", "onReady", "onChangeInventory", "disconnect", "serverTick"}, at = @At("HEAD"))
    private void auramchronos$wake(CallbackInfo callback) { Inputs.change(this); }
}

@Pseudo
@Mixin(targets = "appeng.me.cluster.implementations.QuantumCluster", remap = false)
abstract class ChronosQuantumCluster {
    @Shadow private QuantumBridgeBlockEntity center;
    @Inject(method = "updateStatus", at = @At("RETURN"))
    private void auramchronos$refresh(CallbackInfo callback) {
        if (MachineEngine.INSTALLED && center != null) Networks.refresh(center);
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void auramchronos$detach(CallbackInfo callback) {
        if (MachineEngine.INSTALLED && center != null) Networks.detach(center);
    }
}

@Pseudo
@Mixin(targets = "appeng.me.service.TickManagerService", remap = false)
abstract class ChronosGridService implements BusPlans.Controller, Buses.Schedule {
    @Shadow @Final private Map<IGridNode, TickTracker> awake;
    @Shadow private long currentTick;
    @Shadow protected abstract void removeFromQueue(IGridNode node, TickTracker tracker);
    @Shadow protected abstract void addToQueue(IGridNode node, TickTracker tracker);

    @Override public void auramchronos$again(IGridNode node) {
        var tracker = awake.get(node);
        if (tracker == null || tracker.getNextTick() <= currentTick) return;
        removeFromQueue(node, tracker);
        tracker.setLastTick(currentTick - tracker.getCurrentRate());
        addToQueue(node, tracker);
    }

    @Override public int auramchronos$turns(IGridNode node) {
        var tracker = awake.get(node);
        return tracker == null ? 1 : (int) Math.max(1, tracker.getNextTick() - currentTick);
    }

    @Inject(method = "unsafeTickingRequest", at = @At("RETURN"))
    private void auramchronos$expect(TickTracker tracker, int elapsed, CallbackInfoReturnable<TickRateModulation> callback) {
        if (!MachineEngine.INSTALLED || !(tracker.getNode().getOwner() instanceof IOBusPart part)) return;
        int rate = tracker.getCurrentRate(), least = tracker.getRequest().minTickRate(), most = tracker.getRequest().maxTickRate();
        int next = switch (callback.getReturnValue()) {
            case URGENT -> least;
            case FASTER -> rate - 2;
            case SLOWER -> rate + 1;
            case SAME -> rate;
            default -> -1;
        };
        if (next != -1) Buses.expect(part, Math.max(least, Math.min(most, next)));
    }

    @Unique private long auramchronos$generation;
    @Override public long auramchronos$generation() { return auramchronos$generation; }

    @Inject(method = "addNode", at = @At("RETURN"))
    private void auramchronos$join(IGridNode node, CompoundTag tag, CallbackInfo callback) {
        if (!MachineEngine.INSTALLED) return;
        auramchronos$generation++;
        var owner = Quantum.actor(node);
        if (owner != null) Networks.refresh(owner);
    }

    @Inject(method = "removeNode", at = @At("HEAD"))
    private void auramchronos$leave(IGridNode node, CallbackInfo callback) {
        if (!MachineEngine.INSTALLED) return;
        auramchronos$generation++;
        if (node.getOwner() instanceof BusPlans.Part part) part.auramchronos$plans().invalidate();
        var owner = Quantum.actor(node);
        if (owner != null) Networks.detach(owner);
    }

    @Inject(method = {"alertDevice", "wakeDevice"}, at = @At("RETURN"))
    private void auramchronos$demand(IGridNode node, CallbackInfoReturnable<Boolean> callback) {
        if (!MachineEngine.INSTALLED || !callback.getReturnValueZ()) return;
        var owner = Quantum.actor(node);
        if (owner != null) Networks.demand(owner);
    }

    @Inject(method = "sleepDevice", at = @At("RETURN"))
    private void auramchronos$sleep(IGridNode node, CallbackInfoReturnable<Boolean> callback) {
        if (!MachineEngine.INSTALLED || !callback.getReturnValueZ()) return;
        var owner = Quantum.actor(node);
        if (owner != null) Inputs.change(owner);
    }

    @Inject(method = "unsafeTickingRequest", at = @At("HEAD"))
    private void auramchronos$service(TickTracker tracker, int elapsed, CallbackInfoReturnable<TickRateModulation> callback) {
        if (!MachineEngine.INSTALLED) return;
        var owner = Quantum.actor(tracker.getNode());
        if (owner == null) return;
        var network = MachineEngine.network(owner.getLevel());
        if (network != null) network.serviced(owner);
    }
}

@Pseudo
@Mixin(targets = "appeng.blockentity.misc.ChargerBlockEntity", remap = false)
abstract class ChronosGridCharger implements Quantum.Charger {
    @Shadow protected abstract void doWork(int elapsed);
    @Override public void auramchronos$charge(int elapsed) { doWork(elapsed); }

    @Inject(method = "tickingRequest", at = @At("HEAD"), cancellable = true)
    private void auramchronos$charge(IGridNode node, int elapsed, CallbackInfoReturnable<TickRateModulation> callback) {
        if (MachineEngine.INSTALLED && Quantum.charge((ChargerBlockEntity) (Object) this, elapsed))
            callback.setReturnValue(TickRateModulation.FASTER);
    }
}
