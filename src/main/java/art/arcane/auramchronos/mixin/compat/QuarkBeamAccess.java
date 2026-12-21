package art.arcane.auramchronos.mixin.compat;

import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "org.violetmoon.quark.content.tools.module.BeaconRedirectionModule", remap = false)
public interface QuarkBeamAccess {
    @Invoker("tickBeacon")
    static int auramchronos$redirect(BeaconBlockEntity live, int index) { throw new AssertionError(); }
}
