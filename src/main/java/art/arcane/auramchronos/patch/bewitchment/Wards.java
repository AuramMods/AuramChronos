package art.arcane.auramchronos.patch.bewitchment;

import art.arcane.auramchronos.mods.Bewitchment;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Set;
import java.util.function.Predicate;

// The searches are in Bewitchment's own mixin, so this one has to come after it.
@Mixin(value = LivingEntity.class, priority = 1500)
abstract class Wards {
    @WrapOperation(method = "/\\$bewitchment\\$modifyDamage/", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lmoriyashiine/bewitchment/common/misc/BWUtil;getBlockPoses(Lnet/minecraft/core/BlockPos;ILjava/util/function/Predicate;)Ljava/util/Set;"))
    private Set<BlockPos> auramchronos$glyphs(BlockPos origin, int radius, Predicate<BlockPos> wanted, Operation<Set<BlockPos>> original) {
        return Bewitchment.glyphs(((LivingEntity) (Object) this).level(), origin, radius, wanted, () -> original.call(origin, radius, wanted));
    }

    @WrapOperation(method = {"/\\$bewitchment\\$modifyDamage/", "/\\$bewitchment\\$canHaveStatusEffect/"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lmoriyashiine/bewitchment/common/misc/BWUtil;getClosestBlockPos(Lnet/minecraft/core/BlockPos;ILjava/util/function/Predicate;)Lnet/minecraft/core/BlockPos;"))
    private BlockPos auramchronos$sigil(BlockPos origin, int radius, Predicate<BlockPos> wanted, Operation<BlockPos> original) {
        return Bewitchment.sigil(((LivingEntity) (Object) this).level(), origin, radius, wanted, () -> original.call(origin, radius, wanted));
    }
}
