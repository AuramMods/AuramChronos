package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Lookups;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Shelf;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.Optional;

@Mixin(RecipeManager.class)
abstract class ChronosRecipes implements Lookups.Book {
    @Shadow private <Input extends Container, Made extends Recipe<Input>> Map<ResourceLocation, Made> byType(RecipeType<Made> type) { throw new AssertionError(); }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Override public Map<ResourceLocation, ?> auramchronos$recipes(RecipeType<?> type) { return byType((RecipeType) type); }

    @SuppressWarnings("unchecked")
    @WrapMethod(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;")
    private <Input extends Container, Made extends Recipe<Input>> Optional<Made> auramchronos$find(RecipeType<Made> type, Input input, Level level,
                                                                                                    Operation<Optional<Made>> original) {
        if (!MachineEngine.INSTALLED || !Lookups.busy()) return original.call(type, input, level);
        return Lookups.find(byType(type), type, input, level, null, found -> found == null ? Optional.empty() : Optional.of((Made) found.getValue()),
                () -> original.call(type, input, level));
    }

    @SuppressWarnings("unchecked")
    @WrapMethod(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;Lnet/minecraft/resources/ResourceLocation;)Ljava/util/Optional;")
    private <Input extends Container, Made extends Recipe<Input>> Optional<Pair<ResourceLocation, Made>> auramchronos$find(RecipeType<Made> type, Input input,
            Level level, ResourceLocation last, Operation<Optional<Pair<ResourceLocation, Made>>> original) {
        if (!MachineEngine.INSTALLED || !Lookups.busy()) return original.call(type, input, level, last);
        return Lookups.find(byType(type), type, input, level, last,
                found -> found == null ? Optional.empty() : Optional.of(Pair.of(found.getKey(), (Made) found.getValue())),
                () -> original.call(type, input, level, last));
    }

    @WrapOperation(method = {"getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;",
            "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;Lnet/minecraft/resources/ResourceLocation;)Ljava/util/Optional;",
            "getRecipesFor"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/RecipeManager;byType(Lnet/minecraft/world/item/crafting/RecipeType;)Ljava/util/Map;"))
    private <Input extends Container, Made extends Recipe<Input>> Map<ResourceLocation, Made> auramchronos$shelf(RecipeManager recipes, RecipeType<Made> type,
            Operation<Map<ResourceLocation, Made>> original, @Local(argsOnly = true) Container input, @Local(argsOnly = true) Level level) {
        return Shelf.narrow(original.call(recipes, type), type, input, level);
    }
}
