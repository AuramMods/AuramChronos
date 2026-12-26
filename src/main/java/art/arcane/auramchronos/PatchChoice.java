package art.arcane.auramchronos;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Leaves other mods alone when the game was started without Chronos. */
public final class PatchChoice implements IMixinConfigPlugin {
    // Asking MachineEngine would load game classes before the game is ready for them.
    private static final boolean INSTALLED = Boolean.parseBoolean(System.getProperty("auramchronos.engine", "true"));

    @Override public boolean shouldApplyMixin(String target, String mixin) { return INSTALLED; }
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
