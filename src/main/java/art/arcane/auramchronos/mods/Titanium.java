package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.AuramChronos;
import art.arcane.auramchronos.Lookups;
import art.arcane.auramchronos.Patch;
import com.google.common.collect.ImmutableMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.RandomAccess;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** A stonework factory asks for the generator recipes and tries to smelt each occupied slot every turn. */
@Mod.EventBusSubscriber(modid = AuramChronos.MOD_ID)
public final class Titanium {
    private static final Patch PATCH = Patch.named("titanium");
    private static final Map<RecipeType<?>, Recipes<Item, ?>> LISTS = new IdentityHashMap<>();
    static { Patch.whenStopped(LISTS::clear); }

    private Titanium() {}

    @SubscribeEvent public static void reload(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) LISTS.clear();
    }

    /** A snapshot belongs to the type map itself. Script loaders can also edit a mutable map in place. */
    static final class Recipes<Key, T> {
        private final Map<?, T> source;
        final List<T> values;
        private final Map<Key, List<T>> candidates = new IdentityHashMap<>();

        Recipes(Map<?, T> source) {
            this.source = source;
            values = new ArrayList<>(source.values());
        }

        boolean current(Map<?, ?> map) {
            if (source != map || values.size() != map.size()) return false;
            if (map instanceof ImmutableMap<?, ?>) return true;
            int index = 0;
            for (var recipe : map.values()) if (values.get(index++) != recipe) return false;
            return true;
        }

        T first(Key key, Predicate<T> possible, Predicate<T> accepts) {
            var few = candidates.get(key);
            if (few == null) {
                few = values.stream().filter(possible).toList();
                if (candidates.size() >= 192) candidates.clear();
                candidates.put(key, few);
            }
            for (var recipe : few) if (accepts.test(recipe)) return recipe;
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Recipe<?>> Recipes<Item, T> list(Lookups.Book book, RecipeType<T> type) {
        var all = (Map<?, T>) book.auramchronos$recipes(type);
        var known = (Recipes<Item, T>) LISTS.get(type);
        if (known == null || !known.current(all)) LISTS.put(type, known = new Recipes<>(all));
        return known;
    }

    // During a comparison let Titanium's own smelting search call its unmodified getRecipes too.
    private static boolean comparingSmelt;

    public static <T extends Recipe<?>> List<T> recipes(Level level, RecipeType<T> type, Supplier<List<T>> original) {
        if (!PATCH.on() || !(level instanceof ServerLevel world) || !world.getServer().isSameThread() || comparingSmelt
                || !(level.getRecipeManager() instanceof Lookups.Book book)) return original.get();
        return Sure.answer(PATCH, () -> new RecipeView<>(list(book, type).values), original, List::equals);
    }

    public static SmeltingRecipe smelt(Level level, ItemStack stack, Supplier<SmeltingRecipe> original) {
        if (!PATCH.on() || !(level instanceof ServerLevel world) || !world.getServer().isSameThread() || stack == null
                || !(level.getRecipeManager() instanceof Lookups.Book book)) return original.get();
        if (!PATCH.checking()) return first(book, stack);
        return Sure.checked(PATCH, () -> Optional.ofNullable(first(book, stack)), () -> {
            comparingSmelt = true;
            try { return Optional.ofNullable(original.get()); }
            finally { comparingSmelt = false; }
        }, (quick, expected) -> quick.orElse(null) == expected.orElse(null)).orElse(null);
    }

    // Titanium only tests ingredient zero. A custom recipe or ingredient may depend on more than the item.
    private static SmeltingRecipe first(Lookups.Book book, ItemStack stack) {
        return list(book, RecipeType.SMELTING).first(stack.getItem(), recipe -> {
            if (recipe.getClass() != SmeltingRecipe.class) return true;
            var ingredient = recipe.getIngredients().get(0);
            return ingredient.getClass() != Ingredient.class || ingredient.test(stack);
        }, recipe -> recipe.getIngredients().get(0).test(stack));
    }

    /** The machines only read. Other users of Titanium can still edit their own list. */
    static final class RecipeView<T> extends AbstractList<T> implements RandomAccess {
        private List<T> values;
        private boolean shared = true;

        RecipeView(List<T> values) { this.values = values; }

        private List<T> mutable() {
            if (shared) {
                values = new ArrayList<>(values);
                shared = false;
            }
            return values;
        }

        @Override public T get(int index) { return values.get(index); }
        @Override public int size() { return values.size(); }
        @Override public T set(int index, T element) { return mutable().set(index, element); }
        @Override public void add(int index, T element) { mutable().add(index, element); modCount++; }
        @Override public T remove(int index) { var result = mutable().remove(index); modCount++; return result; }
    }
}
