package art.arcane.auramchronos.smoke.mixin;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.stacks.AEKey;
import appeng.blockentity.misc.ChargerBlockEntity;
import art.arcane.auramchronos.smoke.EngineBusReplay;
import art.arcane.auramchronos.smoke.EngineReplay;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {"appeng.parts.automation.ImportBusPart", "appeng.parts.automation.ExportBusPart"}, remap = false)
abstract class ChronosBusProbe {
    @WrapMethod(method = "doBusWork")
    private boolean chronosSmoke$bus(IGrid grid, Operation<Boolean> original) {
        var previous = EngineBusReplay.enter(this);
        try {
            boolean moved = original.call(grid);
            if (moved) EngineReplay.service(this, "worked");
            return moved;
        } finally {
            EngineBusReplay.leave(previous);
        }
    }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.IOBusPart", remap = false)
abstract class ChronosBusRequestProbe {
    @WrapMethod(method = "tickingRequest")
    private TickRateModulation chronosSmoke$request(IGridNode node, int elapsed, Operation<TickRateModulation> original) {
        EngineReplay.service(this, "request");
        var result = original.call(node, elapsed);
        EngineReplay.service(this, result.name() + ":" + elapsed);
        return result;
    }
}

@Pseudo
@Mixin(targets = "appeng.util.prioritylist.PrecisePriorityList", remap = false)
abstract class ChronosImportProbe {
    @Inject(method = "getItems", at = @At("HEAD"))
    private void chronosSmoke$types(CallbackInfoReturnable<Iterable<AEKey>> callback) { EngineBusReplay.scan(true); }
}

@Pseudo
@Mixin(targets = "appeng.util.ConfigInventory", remap = false)
abstract class ChronosExportProbe {
    @Inject(method = "getKey", at = @At("HEAD"))
    private void chronosSmoke$key(CallbackInfoReturnable<AEKey> callback) { EngineBusReplay.scan(false); }
}

@Pseudo
@Mixin(targets = "art.arcane.auramtechprogression.compat.networking.NetworkingProgress", remap = false)
abstract class ChronosProgressProbe {
    @Inject(method = "bus", at = @At("HEAD"))
    private static void chronosSmoke$progress(IGridNode node, String operation, CallbackInfo callback) {
        if (node != null) EngineReplay.service(node.getOwner(), "progress");
    }
}

@Pseudo
@Mixin(targets = "appeng.me.service.EnergyService", remap = false)
abstract class ChronosBusEnergyProbe {
    @Inject(method = "extractAEPower", at = @At("RETURN"))
    private void chronosSmoke$energy(double amount, Actionable mode, PowerMultiplier multiplier, CallbackInfoReturnable<Double> callback) {
        if (mode == Actionable.MODULATE) EngineBusReplay.energy(callback.getReturnValueD());
    }
}

@Pseudo
@Mixin(targets = "appeng.me.storage.NetworkStorage", remap = false)
abstract class ChronosStorageProbe {
    @Inject(method = {"insert", "extract"}, at = @At("RETURN"))
    private void chronosSmoke$transfer(AEKey key, long offered, Actionable mode, IActionSource source, CallbackInfoReturnable<Long> callback) {
        EngineBusReplay.transaction(source, key, offered, mode, callback.getReturnValueJ());
    }
}

@Pseudo
@Mixin(targets = "appeng.blockentity.misc.ChargerBlockEntity", remap = false)
abstract class ChronosChargerProbe {
    @WrapMethod(method = "tickingRequest")
    private TickRateModulation chronosSmoke$request(IGridNode node, int elapsed, Operation<TickRateModulation> original) {
        EngineReplay.service(this, "request");
        var result = original.call(node, elapsed);
        EngineReplay.service(this, result.name() + ":" + elapsed);
        return result;
    }

    @WrapMethod(method = "doWork")
    private void chronosSmoke$charge(int elapsed, Operation<Void> original) {
        var previous = EngineBusReplay.enterCharge(this);
        try {
            original.call(elapsed);
            if (((ChargerBlockEntity) (Object) this).isWorking()) EngineReplay.service(this, "worked");
        } finally {
            EngineBusReplay.leave(previous);
        }
    }
}
