package art.arcane.auramchronos.patch.amendments;

import art.arcane.auramchronos.mods.Cauldrons;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.mehvahdjukaar.amendments.common.recipe.FluidAndItemCraftResult;
import net.mehvahdjukaar.moonlight.api.fluids.SoftFluidStack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Pseudo
@Mixin(targets = "net.mehvahdjukaar.amendments.common.block.CommonCauldronCode", remap = false)
abstract class CauldronCrafts {
    @WrapOperation(method = "attemptInWorldCrafting", remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/mehvahdjukaar/amendments/common/recipe/CauldronRecipeUtils;craft(Lnet/minecraft/world/level/Level;ZILnet/mehvahdjukaar/moonlight/api/fluids/SoftFluidStack;Ljava/util/List;)Lnet/mehvahdjukaar/amendments/common/recipe/FluidAndItemCraftResult;"))
    private static FluidAndItemCraftResult auramchronos$craft(Level level, boolean boiling, int capacity, SoftFluidStack fluid, List<ItemStack> items,
                                                              Operation<FluidAndItemCraftResult> original, @Local(argsOnly = true) BlockPos pos) {
        return Cauldrons.craft(level, pos, boiling, capacity, fluid.getHolder(), fluid.getCount(), fluid.getTag(), items,
                () -> original.call(level, boiling, capacity, fluid, items));
    }
}
