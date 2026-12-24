package art.arcane.auramchronos.mixin.compat;

import appeng.api.behaviors.StackExportStrategy;
import appeng.api.behaviors.StackImportStrategy;
import appeng.api.behaviors.StackTransferContext;
import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.config.SchedulingMode;
import appeng.api.config.Settings;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.core.definitions.AEItems;
import appeng.me.helpers.MachineSource;
import appeng.parts.automation.ExportBusPart;
import appeng.parts.automation.HandlerStrategy;
import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.ImportBusPart;
import appeng.parts.automation.StackWorldBehaviors;
import appeng.util.BlockApiCache;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import art.arcane.auramchronos.BusPlans;
import art.arcane.auramchronos.Buses;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Networks;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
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
abstract class ChronosBuses implements BusPlans.Part, Buses.Bus {
    @Shadow private boolean pendingPulse;
    @Shadow protected abstract IPartitionList getFilter();
    @Unique private final Buses.Errand auramchronos$errand = new Buses.Errand();
    @Override public Buses.Errand auramchronos$errand() { return auramchronos$errand; }
    @Override public IPartitionList auramchronos$filter() { return getFilter(); }
    @Override public int auramchronos$slots() { return availableSlots(); }
    @Override public boolean auramchronos$inverted() { return ((IOBusPart) (Object) this).isUpgradedWith(AEItems.INVERTER_CARD); }
    @Override public FuzzyMode auramchronos$fuzzy() {
        var part = (IOBusPart) (Object) this;
        return part.isUpgradedWith(AEItems.FUZZY_CARD) ? part.getConfigManager().getSetting(Settings.FUZZY_MODE) : null;
    }

    @WrapOperation(method = "tickingRequest", at = @At(value = "INVOKE", target = "Lappeng/parts/automation/IOBusPart;doBusWork(Lappeng/api/networking/IGrid;)Z"))
    private boolean auramchronos$work(IOBusPart part, IGrid grid, Operation<Boolean> original) {
        return MachineEngine.INSTALLED && auramchronos$strategy() != null ? Buses.work(part, () -> original.call(part, grid)) : original.call(part, grid);
    }

    @WrapMethod(method = "tickingRequest")
    private TickRateModulation auramchronos$visit(IGridNode node, int elapsed, Operation<TickRateModulation> original) {
        boolean pulse = pendingPulse;
        var rate = original.call(node, elapsed);
        if (!auramchronos$errand.waiting()) return rate;
        // A visit that only asked a question has not used up its redstone pulse.
        pendingPulse = pulse;
        return TickRateModulation.SAME;
    }
    @Shadow protected abstract int availableSlots();
    @Unique private final Networks.PartPlan<BusPlans.Plan> auramchronos$plans = new Networks.PartPlan<>();
    @Override public Networks.PartPlan<BusPlans.Plan> auramchronos$plans() { return auramchronos$plans; }
    @Override public int auramchronos$capacity() { return availableSlots(); }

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
        var known = Buses.types(filter);
        if (known != null) {
            keyTypes = known;
            return List.of();
        }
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
        if (mode == SchedulingMode.DEFAULT) {
            int limit = original.call(part), next = Buses.next(cursor.get(), limit);
            if (next >= 0) {
                if (next == limit) return 0;
                cursor.set(next);
                return limit;
            }
        }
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

@Pseudo
@Mixin(targets = "appeng.parts.automation.ImportBusPart", remap = false)
abstract class ChronosImportBus implements Buses.Bus {
    @Shadow private StackImportStrategy importStrategy;
    @Override public boolean auramchronos$imports() { return true; }
    @Override public Object auramchronos$strategy() {
        if (importStrategy == null) {
            var part = (ImportBusPart) (Object) this;
            var pos = part.getHost().getBlockEntity().getBlockPos().relative(part.getSide());
            importStrategy = StackWorldBehaviors.createImportFacade((ServerLevel) part.getLevel(), pos, part.getSide().getOpposite());
        }
        return importStrategy instanceof Buses.Strategies ? importStrategy : null;
    }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.ExportBusPart", remap = false)
abstract class ChronosExportBus implements Buses.Bus {
    @Shadow protected abstract StackExportStrategy getExportStrategy();
    @Override public boolean auramchronos$imports() { return false; }
    @Override public Object auramchronos$strategy() { return getExportStrategy() instanceof Buses.Strategies strategies ? strategies : null; }

    @WrapOperation(method = "doBusWork", at = @At(value = "INVOKE", target = "Lappeng/util/ConfigInventory;getKey(I)Lappeng/api/stacks/AEKey;"))
    private AEKey auramchronos$offer(ConfigInventory config, int slot, Operation<AEKey> original) {
        return Buses.blocked(slot) ? null : original.call(config, slot);
    }
}

@Pseudo
@Mixin(targets = {"appeng.parts.automation.StackImportFacade", "appeng.parts.automation.StackExportFacade"}, remap = false)
abstract class ChronosBusStrategies implements Buses.Strategies {
    @Shadow(remap = false) @Final private List<?> strategies;
    @Override public List<?> auramchronos$strategies() { return strategies; }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.StorageImportStrategy", remap = false)
abstract class ChronosPull implements Buses.Reach {
    @Shadow @Final private BlockApiCache<?> apiCache;
    @Shadow @Final private Direction fromSide;
    @Shadow @Final private HandlerStrategy<?, ?> conversion;
    @Unique private final Buses.Mirror auramchronos$mirror = new Buses.Mirror();
    @Override public Object auramchronos$neighbor() { return apiCache.find(fromSide); }
    @Override public HandlerStrategy<?, ?> auramchronos$handling() { return conversion; }
    @Override public Buses.Mirror auramchronos$mirror() { return auramchronos$mirror; }

    @WrapMethod(method = "transfer")
    private boolean auramchronos$pull(StackTransferContext context, Operation<Boolean> original) {
        var moved = MachineEngine.INSTALLED ? Buses.pull(this, context) : null;
        return moved != null ? moved : original.call(context);
    }
}

@Pseudo
@Mixin(targets = "appeng.parts.automation.StorageExportStrategy", remap = false)
abstract class ChronosPush implements Buses.Reach {
    @Shadow @Final private BlockApiCache<?> apiCache;
    @Shadow @Final private Direction fromSide;
    @Shadow @Final private HandlerStrategy<?, ?> handlerStrategy;
    @Unique private final Buses.Mirror auramchronos$mirror = new Buses.Mirror();
    @Override public Object auramchronos$neighbor() { return apiCache.find(fromSide); }
    @Override public HandlerStrategy<?, ?> auramchronos$handling() { return handlerStrategy; }
    @Override public Buses.Mirror auramchronos$mirror() { return auramchronos$mirror; }

    @WrapOperation(method = {"transfer", "push"}, at = @At(value = "INVOKE",
            target = "Lappeng/parts/automation/HandlerStrategy;insert(Ljava/lang/Object;Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J"))
    private long auramchronos$push(HandlerStrategy<?, ?> strategy, Object neighbor, AEKey what, long amount, Actionable mode, Operation<Long> original) {
        long moved = MachineEngine.INSTALLED ? Buses.push(neighbor, what, amount, mode) : -1;
        return moved >= 0 ? moved : original.call(strategy, neighbor, what, amount, mode);
    }
}
