package art.arcane.auramchronos.patch.bewitchment;

import art.arcane.auramchronos.mods.Bewitchment;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.Set;
import java.util.function.Predicate;

// The mod asks from inside its own mixins, which another mixin cannot reach. So this notes who is being asked about.
@Mixin(LivingEntity.class)
abstract class Wards {
    @WrapMethod(method = "getDamageAfterArmorAbsorb")
    private float auramchronos$hit(DamageSource source, float amount, Operation<Float> original) {
        return Bewitchment.about((LivingEntity) (Object) this, () -> original.call(source, amount));
    }

    @WrapMethod(method = "canBeAffected")
    private boolean auramchronos$effect(MobEffectInstance effect, Operation<Boolean> original) {
        return Bewitchment.about((LivingEntity) (Object) this, () -> original.call(effect));
    }
}

@Pseudo
@Mixin(targets = "moriyashiine.bewitchment.common.misc.BWUtil", remap = false)
abstract class WardSearch {
    @WrapMethod(method = "getBlockPoses", remap = false)
    private static Set<BlockPos> auramchronos$glyphs(BlockPos origin, int radius, Predicate<BlockPos> wanted, Operation<Set<BlockPos>> original) {
        return Bewitchment.glyphs(origin, radius, wanted, () -> original.call(origin, radius, wanted));
    }

    @WrapMethod(method = "getClosestBlockPos", remap = false)
    private static BlockPos auramchronos$sigil(BlockPos origin, int radius, Predicate<BlockPos> wanted, Operation<BlockPos> original) {
        return Bewitchment.sigil(origin, radius, wanted, () -> original.call(origin, radius, wanted));
    }
}
