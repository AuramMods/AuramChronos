package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.Lookups;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import java.util.Optional;

/**
 * Recipe Essentials puts its own manager in place of the game's. It lists every match to keep its cache honest and
 * only then asks the original, so the question has to be caught before that.
 */
@Pseudo
@Mixin(targets = "com.recipeessentials.recipecache.RecipeManager", remap = false)
abstract class ChronosSharedRecipes {
    @WrapMethod(method = "m_44015_", remap = false)
    private Optional<?> auramchronos$find(RecipeType<?> type, Container input, Level level, Operation<Optional<?>> original) {
        if (!MachineEngine.INSTALLED || !Lookups.busy()) return original.call(type, input, level);
        return Lookups.find(((Lookups.Book) this).auramchronos$recipes(type), type, input, level, null,
                found -> found == null ? Optional.<Recipe<?>>empty() : Optional.<Recipe<?>>of(found.getValue()), () -> original.call(type, input, level));
    }

    @WrapMethod(method = "m_220248_", remap = false)
    private Optional<?> auramchronos$find(RecipeType<?> type, Container input, Level level, ResourceLocation last, Operation<Optional<?>> original) {
        if (!MachineEngine.INSTALLED || !Lookups.busy()) return original.call(type, input, level, last);
        return Lookups.find(((Lookups.Book) this).auramchronos$recipes(type), type, input, level, last,
                found -> found == null ? Optional.empty() : Optional.of(Pair.of(found.getKey(), found.getValue())), () -> original.call(type, input, level, last));
    }
}
