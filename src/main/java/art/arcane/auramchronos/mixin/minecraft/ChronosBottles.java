package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineReads;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BrewingStandBlockEntity.class)
abstract class ChronosBottles implements MachineReads.Bottles {
    @Shadow private NonNullList<ItemStack> items;
    @Shadow private boolean[] lastPotionCount;

    @Override public MachineReads.Flags auramchronos$bottleFlags() {
        return MachineReads.Flags.read(!items.get(0).isEmpty(), !items.get(1).isEmpty(), !items.get(2).isEmpty(), lastPotionCount);
    }

    @WrapOperation(method = "serverTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;getPotionBits()[Z"))
    private static boolean[] auramchronos$flags(BrewingStandBlockEntity stand, Operation<boolean[]> original) {
        var runtime = Chronos.current(stand.getLevel(), Chronos.Site.BOTTLES);
        if (runtime == null || stand.getClass() != BrewingStandBlockEntity.class) return original.call(stand);
        var reads = runtime.reads();
        var previous = ((ChronosBottles) (Object) stand).lastPotionCount;
        if (reads.applyingBottles()) return reads.reuseBottles(stand, previous, null) ? previous : original.call(stand);
        var actual = original.call(stand);
        reads.reuseBottles(stand, previous, actual);
        return actual;
    }
}
