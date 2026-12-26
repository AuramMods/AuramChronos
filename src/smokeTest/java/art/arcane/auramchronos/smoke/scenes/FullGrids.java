package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Random;

/** Grids filled in for recipes of every kind the pack has, some of them with a mistake in them, and things to smelt. */
final class FullGrids implements Scene {
    private static final int GRIDS = 240, A_TURN = 8;
    private int result = 1, made, asked;

    @Override public String mod() { return "minecraft"; }

    @Override public void build(ServerLevel world, BlockPos middle) {}

    private void note(Object answer) { result = result * 31 + String.valueOf(answer).hashCode(); }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        var manager = world.getRecipeManager();
        // The same order both times, and the kinds of recipe mixed.
        var recipes = new ArrayList<>(manager.getAllRecipesFor(RecipeType.CRAFTING));
        recipes.sort(Comparator.comparing(Recipe::getId));
        for (int count = 0; count < A_TURN && asked < GRIDS; count++, asked++) {
            var random = new Random(asked * 31L + 5);
            var recipe = recipes.get(random.nextInt(recipes.size()));
            var items = NonNullList.withSize(9, ItemStack.EMPTY);
            int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 3;
            var wanted = recipe.getIngredients();
            for (int index = 0; index < Math.min(9, wanted.size()); index++) {
                var choices = wanted.get(index).getItems();
                if (choices.length > 0 && index / width < 3) items.set(index / width * 3 + index % width, choices[random.nextInt(choices.length)].copyWithCount(1));
            }
            // Every fourth grid is wrong, and one in forty is empty.
            if (asked % 4 == 3) items.set(random.nextInt(9), new ItemStack(Items.STRUCTURE_VOID));
            if (asked % 40 == 0) items.clear();
            var grid = new TransientCraftingContainer(null, 3, 3, items);
            var first = manager.getRecipeFor(RecipeType.CRAFTING, grid, world);
            if (first.isPresent()) made++;
            note(first.map(Recipe::getId).orElse(null));
            note(manager.getRecipesFor(RecipeType.CRAFTING, grid, world).stream().map(Recipe::getId).toList());
            note(manager.getRecipeFor(RecipeType.CRAFTING, grid, world, recipe.getId()).map(found -> found.getFirst()).orElse(null));
            var oven = new SimpleContainer(items.get(4).isEmpty() ? new ItemStack(Items.RAW_IRON) : items.get(4));
            note(manager.getRecipeFor(RecipeType.SMELTING, oven, world).map(Recipe::getId).orElse(null));
            note(manager.getRecipeFor(RecipeType.SMOKING, oven, world).map(Recipe::getId).orElse(null));
        }
        if (asked < GRIDS) return null;
        if (made < GRIDS / 4) throw new AssertionError("Only " + made + " of the grids made anything");
        return made + " of " + GRIDS + " grids made something, " + Integer.toHexString(result);
    }
}
