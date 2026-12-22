package art.arcane.auramchronos.mixin.compat;

import appeng.api.config.SchedulingMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.me.helpers.MachineSource;
import appeng.parts.automation.ExportBusPart;
import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.ImportBusPart;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import art.arcane.auramchronos.BusPlans;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Networks;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Set;

@Pseudo
@Mixin(targets = "appeng.parts.automation.IOBusPart", remap = false)
abstract class ChronosBuses implements BusPlans.Part, BusPlans.Worker {
    @Shadow protected abstract int availableSlots();
    @Shadow protected abstract boolean canDoBusWork();
    @Shadow protected abstract boolean isSleeping();
    @Shadow protected abstract boolean doBusWork(IGrid grid);
    @Unique private final Networks.PartPlan<BusPlans.Plan> auramchronos$plans = new Networks.PartPlan<>();
    @Unique private boolean auramchronos$moved;
    @Override public Networks.PartPlan<BusPlans.Plan> auramchronos$plans() { return auramchronos$plans; }
    @Override public int auramchronos$capacity() { return availableSlots(); }

    @Override public boolean auramchronos$eligible() {
        return MachineEngine.INSTALLED && !isSleeping() && canDoBusWork();
    }

    @Override public void auramchronos$begin(IGrid grid) {
        BusPlans.enterOwnedCall();
        try {
            auramchronos$moved = doBusWork(grid);
        } finally {
            BusPlans.leaveOwnedCall();
        }
    }

    @Override public boolean auramchronos$moved() { return auramchronos$moved; }

    @WrapMethod(method = "tickingRequest")
    private TickRateModulation auramchronos$work(IGridNode node, int elapsed,
                                                 Operation<TickRateModulation> original) {
        if (MachineEngine.INSTALLED) {
            var result = BusPlans.work((IOBusPart) (Object) this);
            if (result != null) return result;
        }
        return original.call(node, elapsed);
    }

    @Inject(method = {"updateState", "onSettingChanged", "onNeighborChanged", "readFromNBT", "addToWorld"}, at = @At("HEAD"))
    private void auramchronos$invalidate(CallbackInfo callback) {
        if (MachineEngine.INSTALLED) auramchronos$plans.invalidate();
    }
}

@Pseudo
@Mixin(targets = "appeng.helpers.externalstorage.GenericStackInv", remap = false)
abstract class ChronosBusConfig implements BusPlans.Config {
    @Shadow @Final protected GenericStack[] stacks;
    @Unique private long auramchronos$revision;
    @Override public long auramchronos$revision() { return auramchronos$revision; }
    @Override public long auramchronos$occupied(int limit) {
        long mask = 0;
        for (int slot = 0; slot < limit; slot++) if (stacks[slot] != null) mask |= 1L << slot;
        return mask;
    }

    @Inject(method = "onChange", at = @At("HEAD"))
    private void auramchronos$edit(CallbackInfo callback) {
        if (MachineEngine.INSTALLED && (Object) this instanceof ConfigInventory) auramchronos$revision++;
    }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.StackTransferContextImpl", remap = false)
abstract class ChronosImportTypes {
    @Shadow @Final private IActionSource actionSource;
    @Shadow @Final @Mutable private Set<AEKeyType> keyTypes;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lappeng/util/prioritylist/IPartitionList;getItems()Ljava/lang/Iterable;"))
    private Iterable<AEKey> auramchronos$types(IPartitionList filter, Operation<Iterable<AEKey>> original) {
        if (MachineEngine.INSTALLED && actionSource instanceof MachineSource source && source.machine().orElse(null) instanceof ImportBusPart part) {
            var plan = BusPlans.select(part, filter, null);
            if (plan != null) {
                keyTypes = plan.types();
                return List.of();
            }
        }
        return original.call(filter);
    }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.ExportBusPart", remap = false)
abstract class ChronosExportSlots {
    @WrapOperation(method = "doBusWork", at = @At(value = "INVOKE", target = "Lappeng/parts/automation/ExportBusPart;availableSlots()I"))
    private int auramchronos$next(ExportBusPart part, Operation<Integer> original, @Local SchedulingMode mode,
                                  @Local(ordinal = 0) LocalIntRef cursor) {
        if (MachineEngine.INSTALLED && (mode == SchedulingMode.DEFAULT || cursor.get() == 0)) {
            var plan = BusPlans.select(part, null, mode);
            if (plan != null) {
                int next = plan.slots().next(cursor.get());
                if (next == plan.slots().limit()) return 0;
                cursor.set(next);
                return plan.slots().limit();
            }
        }
        return original.call(part);
    }
}
