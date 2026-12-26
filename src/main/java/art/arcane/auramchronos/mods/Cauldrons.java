package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.Level;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Amendments lets items react in a cauldron. Every item lying in one tries every crafting recipe with every container
 * the liquid fits in, each turn, for as long as it lies there. The answer cannot change until the contents do.
 */
public final class Cauldrons {
    private static final Patch PATCH = Patch.named("amendments");
    /** Try again now and then anyway, in case a recipe looks at something other than what is in the cauldron. */
    private static final int AGAIN = 100;
    private static final Map<Level, Map<BlockPos, Failure>> WORLDS = new IdentityHashMap<>();
    static { Patch.whenStopped(WORLDS::clear); }

    /** Contents that made nothing. */
    private record Failure(int turn, RecipeManager recipes, boolean boiling, int capacity, Holder<?> fluid, int amount, CompoundTag tag, List<ItemStack> items) {
        boolean still(int now, RecipeManager recipes, boolean boiling, int capacity, Holder<?> fluid, int amount, CompoundTag tag, List<ItemStack> items) {
            if (now - turn >= AGAIN || now < turn || this.recipes != recipes || this.boiling != boiling || this.capacity != capacity || this.fluid != fluid
                    || this.amount != amount || this.items.size() != items.size() || !Objects.equals(this.tag, tag)) return false;
            for (int index = 0; index < items.size(); index++) if (!ItemStack.matches(this.items.get(index), items.get(index))) return false;
            return true;
        }
    }

    private Cauldrons() {}

    /** Null when these contents were tried a moment ago and made nothing. */
    public static <Result> Result craft(Level level, BlockPos pos, boolean boiling, int capacity, Holder<?> fluid, int amount, CompoundTag tag, List<ItemStack> items,
                                        Supplier<Result> original) {
        if (!PATCH.on() || !(level instanceof ServerLevel world) || !world.getServer().isSameThread()) return original.get();
        int now = world.getServer().getTickCount();
        var recipes = level.getRecipeManager();
        var tried = WORLDS.computeIfAbsent(level, ignored -> new HashMap<>());
        boolean checking = PATCH.checking();
        long start = checking ? System.nanoTime() : 0;
        var failure = tried.get(pos);
        boolean nothing = failure != null && failure.still(now, recipes, boiling, capacity, fluid, amount, tag, items);
        if (nothing && !checking) return null;
        // Crafting uses the items up, so they are copied before the attempt.
        var before = nothing ? null : new Failure(now, recipes, boiling, capacity, fluid, amount, tag == null ? null : tag.copy(), items.stream().map(ItemStack::copy).toList());
        long middle = checking ? System.nanoTime() : 0;
        var made = original.get();
        if (checking) {
            PATCH.compare(middle - start, nothing ? System.nanoTime() - middle : 0);
            if (nothing && made != null) PATCH.wrong(() -> "cauldron at " + pos + " made " + made);
        }
        if (made != null) tried.remove(pos);
        else if (before != null) {
            if (tried.size() >= 64) tried.values().removeIf(old -> now - old.turn >= AGAIN || now < old.turn);
            tried.put(pos.immutable(), before);
        }
        return made;
    }
}
