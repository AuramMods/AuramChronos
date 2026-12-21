package art.arcane.auramchronos.mixin.compat;

import net.minecraft.world.level.BaseSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "me.desht.pneumaticcraft.common.entity.semiblock.SpawnerAgitatorEntity", remap = false)
public interface AgitatorAccess {
    @Invoker("isAgitated") static boolean auramchronos$agitated(BaseSpawner logic) { throw new AssertionError(); }
}
