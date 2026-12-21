package art.arcane.auramchronos.mixin.compat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "org.violetmoon.quark.content.experimental.module.SpawnerReplacerModule", remap = false)
public interface QuarkSpawnerAccess {
    @Accessor("staticEnabled") static boolean auramchronos$replacing() { throw new AssertionError(); }
}
