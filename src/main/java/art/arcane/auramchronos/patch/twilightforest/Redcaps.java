package art.arcane.auramchronos.patch.twilightforest;

import art.arcane.auramchronos.mods.TwilightForest;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import twilightforest.entity.monster.Redcap;

@Pseudo
@Mixin(targets = "twilightforest.entity.ai.goal.RedcapBaseGoal", remap = false)
abstract class Redcaps {
    @Shadow(remap = false) @Final protected Redcap redcap;

    @WrapMethod(method = "findBlockTNTNearby", remap = false)
    private BlockPos auramchronos$tnt(int range, Operation<BlockPos> original) {
        return TwilightForest.tnt(redcap.level(), redcap.blockPosition(), range, () -> original.call(range));
    }
}
