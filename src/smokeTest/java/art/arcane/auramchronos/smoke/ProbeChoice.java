package art.arcane.auramchronos.smoke;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Leaves the replays' own bookkeeping out of a loaded world, where it would be charged to the mods being timed. */
public final class ProbeChoice implements IMixinConfigPlugin {
    private static final boolean LOADED = Boolean.getBoolean("lab.load"), SCENES = Boolean.getBoolean("lab.scenes");
    private static final Set<String> WANTED = Set.of(
            "ChronosLoadProbe", "ChronosLaneProbe", "ChronosMachineCost", "ChronosStageCost", "ChronosRouteKernel",
            "ChronosRouteCost", "ChronosDecisionProbe", "ChronosTargetCost", "ChronosCrowdCost", "ChronosSensorCost",
            "ChronosRecipeKernel", "ChronosCraftProbe", "ChronosBusCost", "ChronosBusKernel", "ChronosBusChoice",
            "ChronosLookupKernel", "ChronosPipeCost", "ChronosPipeKernel", "ChronosFreightKernel", "ChronosSpawnCost",
            "ChronosSpawnKernel", "ChronosRecipeScan", "ChronosRouteAsk", "ChronosPlaceCost", "ChronosPlaceKernel",
            "ChronosRefusedDig", "ChronosRoadNote", "ChronosAugmentProbe", "ChronosTickerAccess", "ChronosTypeAccess", "ClientHandMixin", "HiddenWindowMixin");

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        var name = mixin.substring(mixin.lastIndexOf('.') + 1);
        if (SCENES) return name.startsWith("ChronosCensus");
        return !name.startsWith("ChronosCensus") && (!LOADED || WANTED.contains(name));
    }
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
