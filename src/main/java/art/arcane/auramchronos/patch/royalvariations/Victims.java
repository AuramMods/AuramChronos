package art.arcane.auramchronos.patch.royalvariations;

import art.arcane.auramchronos.mods.RoyalVariations;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.mongoose.royalvariations.common.entities.ai.ChosenVictimGoal", remap = false)
abstract class Victims extends NearestAttackableTargetGoal<LivingEntity> {
    private Victims(Mob mob, Class<LivingEntity> type, boolean sees) { super(mob, type, sees); }

    @WrapMethod(method = "m_26073_", remap = false)
    private void auramchronos$victim(Operation<Void> original) {
        target = RoyalVariations.find(mob, RoyalVariations.VICTIM, () -> { original.call(); return target; });
    }
}

@Pseudo
@Mixin(targets = "com.mongoose.royalvariations.common.entities.ai.GazeGoal", remap = false)
abstract class Gazes extends NearestAttackableTargetGoal<LivingEntity> {
    private Gazes(Mob mob, Class<LivingEntity> type, boolean sees) { super(mob, type, sees); }

    @WrapMethod(method = "m_26073_", remap = false)
    private void auramchronos$gazed(Operation<Void> original) {
        target = RoyalVariations.find(mob, RoyalVariations.GAZE, () -> { original.call(); return target; });
    }
}
