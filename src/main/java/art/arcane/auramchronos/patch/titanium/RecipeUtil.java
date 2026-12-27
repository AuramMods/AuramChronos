package art.arcane.auramchronos.patch.titanium;

import art.arcane.auramchronos.mods.Titanium;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.List;

@Pseudo
@Mixin(targets = "com.hrznstudio.titanium.util.RecipeUtil", remap = false)
abstract class RecipeUtil {
    @WrapMethod(method = "getRecipes", remap = false)
    private static <T extends Recipe<?>> List<T> auramchronos$recipes(Level level, RecipeType<T> type, Operation<List<T>> original) {
        return Titanium.recipes(level, type, () -> original.call(level, type));
    }

    @WrapMethod(method = "getSmelingRecipeFor", remap = false)
    private static SmeltingRecipe auramchronos$smelt(Level level, ItemStack stack, Operation<SmeltingRecipe> original) {
        return Titanium.smelt(level, stack, () -> original.call(level, stack));
    }
}
