package art.arcane.auramchronos;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The recipes that could take what is in front of them. The game tries every recipe of a type until one fits, and when
 * none does it has tried them all. A furnace with something it cannot smelt does that every turn, and a crafting grid
 * after every click. Whoever searches gets a shorter list in the same order, so the first match, every match and what
 * other mods make of them stay the same. A recipe with a rule of its own is on every list.
 */
public final class Shelf {
    private static final Patch PATCH = Patch.named("recipes");
    private static final int WORTH_SORTING = 32, REMEMBERED = 192;
    private static final Set<RecipeType<?>> OVENS = Set.of(RecipeType.SMELTING, RecipeType.BLASTING, RecipeType.SMOKING, RecipeType.CAMPFIRE_COOKING);
    private static final Map<RecipeType<?>, Shelf> SHELVES = new HashMap<>();
    static { Patch.whenStopped(SHELVES::clear); }

    private final Map<ResourceLocation, ? extends Recipe<?>> all;
    private final int size;
    /** The lists asked for lately. Reading a list off every recipe costs about as much as one search did. */
    private final Map<Item, Map<ResourceLocation, Recipe<?>>> lists = new LinkedHashMap<>(16, .75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Item, Map<ResourceLocation, Recipe<?>>> eldest) { return size() > REMEMBERED; }
    };

    Shelf(Map<ResourceLocation, ? extends Recipe<?>> all) {
        this.all = all;
        size = all.size();
    }

    /** Which items a tag holds decides what a recipe takes. */
    public static void forget() { SHELVES.clear(); }

    // Whether a recipe matches the way the game's own do: every item in the grid is one that some ingredient accepts.
    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        private static final Set<String> RULES = Set.of("matches", "m_5818_", "getIngredients", "m_7527_");
        @Override protected Boolean computeValue(Class<?> type) {
            for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
                if (owner == ShapedRecipe.class || owner == ShapelessRecipe.class || owner == AbstractCookingRecipe.class) return true;
                for (var method : owner.getDeclaredMethods()) if (RULES.contains(method.getName())) return false;
            }
            return false;
        }
    };

    // Another kind of ingredient may accept more than it shows.
    private static boolean accepts(Ingredient ingredient, Item item) {
        if (ingredient.getClass() != Ingredient.class) return true;
        var stacks = ingredient.getItems();
        if (item == Items.AIR) return stacks.length == 0;
        for (var stack : stacks) if (stack.is(item)) return true;
        return false;
    }

    static boolean possible(Recipe<?> recipe, Item item) {
        if (!PLAIN.get(recipe.getClass())) return true;
        var ingredients = recipe.getIngredients();
        // An empty grid only fits a recipe that wants nothing at all.
        if (item == Items.AIR) return ingredients.stream().allMatch(ingredient -> accepts(ingredient, item));
        for (var ingredient : ingredients) if (accepts(ingredient, item)) return true;
        return false;
    }

    private Map<ResourceLocation, Recipe<?>> list(Item item) {
        var known = lists.get(item);
        if (known != null) return known;
        var list = new LinkedHashMap<ResourceLocation, Recipe<?>>();
        for (var entry : all.entrySet()) if (possible(entry.getValue(), item)) list.put(entry.getKey(), entry.getValue());
        lists.put(item, list);
        return list;
    }

    /** The shortest list for what is in these slots. */
    Map<ResourceLocation, Recipe<?>> narrow(Container input, int slots) {
        Map<ResourceLocation, Recipe<?>> best = null;
        Item last = Items.AIR;
        for (int slot = 0; slot < slots; slot++) {
            var item = input.getItem(slot).getItem();
            if (item == last || item == Items.AIR) continue;
            var list = list(last = item);
            if (best == null || list.size() < best.size()) best = list;
        }
        return best == null ? list(Items.AIR) : best;
    }

    /** What to search instead of every recipe of this type, or all of them when the input is nothing this knows. */
    @SuppressWarnings("unchecked")
    public static <Made extends Recipe<?>> Map<ResourceLocation, Made> narrow(Map<ResourceLocation, Made> all, RecipeType<?> type, Container input, Level level) {
        if (!PATCH.on() || all.size() < WORTH_SORTING || input == null || !(level instanceof ServerLevel world) || !world.getServer().isSameThread()) return all;
        int slots;
        if (OVENS.contains(type)) slots = Math.min(1, input.getContainerSize());
        // A pattern looks at no more than the grid.
        else if (type == RecipeType.CRAFTING && input instanceof CraftingContainer grid) slots = Math.min(grid.getWidth() * grid.getHeight(), input.getContainerSize());
        else return all;
        boolean checking = PATCH.checking();
        long start = checking ? System.nanoTime() : 0;
        var shelf = SHELVES.get(type);
        if (shelf == null || shelf.all != all || shelf.size != all.size()) {
            SHELVES.put(type, shelf = new Shelf(all));
            if (checking) shelf.describe(type);
        }
        var narrow = shelf.narrow(input, slots);
        if (checking) check(all, narrow, input, level, start);
        return (Map<ResourceLocation, Made>) (Map<?, ?>) narrow;
    }

    @SuppressWarnings("unchecked")
    private static void check(Map<ResourceLocation, ? extends Recipe<?>> all, Map<ResourceLocation, Recipe<?>> narrow, Container input, Level level, long start) {
        for (var recipe : narrow.values()) ((Recipe<Container>) recipe).matches(input, level);
        long middle = System.nanoTime();
        ResourceLocation missing = null;
        for (var entry : all.entrySet()) if (((Recipe<Container>) entry.getValue()).matches(input, level) && !narrow.containsKey(entry.getKey())) missing = entry.getKey();
        PATCH.compare(middle - start, System.nanoTime() - middle);
        var lost = missing;
        if (lost != null) PATCH.wrong(() -> lost + " was not on the list");
    }

    // For a test world: which recipes have a rule of their own, and so are on every list.
    private void describe(RecipeType<?> type) {
        var odd = new TreeMap<String, Integer>();
        for (var recipe : all.values()) {
            if (!PLAIN.get(recipe.getClass())) odd.merge(recipe.getClass().getName(), 1, Integer::sum);
            else for (var ingredient : List.copyOf(recipe.getIngredients())) if (ingredient.getClass() != Ingredient.class) {
                odd.merge("with " + ingredient.getClass().getName(), 1, Integer::sum);
                break;
            }
        }
        LogUtils.getLogger().info("Chronos shelf: {} {} recipes, on every list: {}", size, type, odd);
    }
}
