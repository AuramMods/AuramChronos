package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CampfireBlockEntity.class)
abstract class ChronosCampfire implements IdleTickers.Fire {
    @Shadow @Final private int[] cookingProgress;

    @Override public IdleTickers.State auramchronos$cooldownState() {
        return IdleTickers.cooling(cookingProgress);
    }
}
