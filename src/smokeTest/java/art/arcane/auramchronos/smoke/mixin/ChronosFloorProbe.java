package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.FloorProbe;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = WalkNodeEvaluator.class, priority = 800)
abstract class ChronosFloorProbe extends NodeEvaluator {
    @Shadow @Final private Long2ObjectMap<BlockPathTypes> pathTypesByPosCache;

    @WrapMethod(method = "getNeighbors")
    private int chronosSmoke$expand(Node[] neighbors, Node center, Operation<Integer> original) {
        var observer = FloorProbe.ENABLED ? ChronosLab.observer(mob) : null;
        var demand = observer == null ? null : observer.searchDemand();
        var probe = demand == null ? null : demand.floor(this);
        if (probe == null) return original.call(neighbors, center);
        return probe.expand(level, nodes, pathTypesByPosCache, entityWidth == 1 && entityDepth == 1 && entityHeight == 2,
                neighbors, center, original);
    }
}
