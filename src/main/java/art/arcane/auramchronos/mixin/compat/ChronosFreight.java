package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.Freight;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mekanism.api.Coord4D;
import mekanism.api.text.EnumColor;
import mekanism.common.content.network.InventoryNetwork;
import mekanism.common.content.network.transmitter.LogisticalTransporterBase;
import mekanism.common.content.transporter.TransporterPathfinder;
import mekanism.common.content.transporter.TransporterStack;
import mekanism.common.lib.inventory.TransitRequest;
import mekanism.common.lib.transmitter.DynamicNetwork;
import mekanism.common.tile.TileEntityLogisticalSorter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Pseudo
@Mixin(targets = "mekanism.common.content.transporter.TransporterPathfinder", remap = false)
abstract class ChronosFreight {
    @WrapMethod(method = "getNewBasePath(Lmekanism/common/content/network/transmitter/LogisticalTransporterBase;Lmekanism/common/content/transporter/TransporterStack;Lmekanism/common/lib/inventory/TransitRequest;ILjava/util/Map;)Lmekanism/common/content/transporter/TransporterPathfinder$Destination;")
    private static TransporterPathfinder.Destination auramchronos$nearest(LogisticalTransporterBase start, TransporterStack stack, TransitRequest request, int min,
            Map<Coord4D, Set<TransporterStack>> additional, Operation<TransporterPathfinder.Destination> original) {
        return Freight.nearest(start, stack, request, min, additional, () -> original.call(start, stack, request, min, additional));
    }

    @WrapMethod(method = "getNewRRPath")
    private static TransporterPathfinder.Destination auramchronos$next(LogisticalTransporterBase start, TransporterStack stack, TransitRequest request,
            TileEntityLogisticalSorter sorter, int min, Operation<TransporterPathfinder.Destination> original) {
        return Freight.next(start, stack, request, sorter, min, () -> original.call(start, stack, request, sorter, min));
    }

    @WrapMethod(method = "getIdlePath")
    private static TransporterPathfinder.IdlePathData auramchronos$home(LogisticalTransporterBase start, TransporterStack stack, Operation<TransporterPathfinder.IdlePathData> original) {
        return Freight.home(start, stack, () -> original.call(start, stack));
    }
}

@Pseudo
@Mixin(targets = "mekanism.common.content.network.transmitter.LogisticalTransporterBase", remap = false)
abstract class ChronosPorter {
    @Shadow(remap = false) protected int delayCount;

    @WrapOperation(method = "onUpdateServer", at = @At(value = "INVOKE", target = "Lmekanism/common/content/network/transmitter/LogisticalTransporterBase;insert(Lnet/minecraft/world/level/block/entity/BlockEntity;Lmekanism/common/lib/inventory/TransitRequest;Lmekanism/api/text/EnumColor;ZI)Lmekanism/common/lib/inventory/TransitRequest$TransitResponse;"))
    private TransitRequest.TransitResponse auramchronos$pull(LogisticalTransporterBase transporter, BlockEntity source, TransitRequest request, EnumColor color, boolean emit, int min,
                                                             Operation<TransitRequest.TransitResponse> original) {
        Freight.waited();
        var response = original.call(transporter, source, request, color, emit, min);
        // Waiting for the way is not a failed attempt, so the pauses between attempts do not grow.
        if (Freight.waited() && response.isEmpty()) delayCount--;
        return response;
    }

    @WrapMethod(method = "recalculate")
    private boolean auramchronos$reroute(int id, TransporterStack stack, BlockPos from, Operation<Boolean> original) {
        return Freight.waiting((LogisticalTransporterBase) (Object) this, stack) || original.call(id, stack, from);
    }
}

@Pseudo
@Mixin(targets = "mekanism.common.content.network.InventoryNetwork", remap = false)
abstract class ChronosPipework extends DynamicNetwork<IItemHandler, InventoryNetwork, LogisticalTransporterBase> implements Freight.Network {
    @Unique private Freight.Lines auramchronos$lines;
    private ChronosPipework(UUID id) { super(id); }

    @Override public Freight.Lines auramchronos$lines() { return auramchronos$lines; }
    @Override public void auramchronos$lines(Freight.Lines lines) { auramchronos$lines = lines; }
    @Override public Map<BlockPos, Set<Direction>> auramchronos$inventories() {
        var inventories = new LinkedHashMap<BlockPos, Set<Direction>>();
        for (var entry : acceptorCache.getAcceptorEntrySet()) inventories.put(entry.getKey(), entry.getValue().keySet());
        return inventories;
    }
}

/** Mekanism drops its own routes here whenever a network changes. */
@Pseudo
@Mixin(targets = "mekanism.common.content.transporter.PathfinderCache", remap = false)
abstract class ChronosWaybill {
    @Inject(method = "onChanged", at = @At("HEAD"))
    private static void auramchronos$change(InventoryNetwork[] networks, CallbackInfo info) {
        for (var network : networks) if (network != null) ((Freight.Network) network).auramchronos$lines(null);
    }
}
