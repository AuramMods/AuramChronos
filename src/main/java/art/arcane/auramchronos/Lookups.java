package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Moves the game's own recipe search to workers for machines from other mods. A machine whose search is still out ends
 * its turn at that point. It is never told there is no recipe, because several mods throw progress away on that answer.
 */
public final class Lookups {
    static final String FAMILY = "recipe-lookup";
    private static final PredictionLane.Source SOURCE = new PredictionLane.Source(FAMILY, PredictionLane.Purpose.LIVE);
    // Scanning a handful of recipes costs less than asking about them.
    private static final int WORTH_ASKING = 12, FAILURE_LIMIT = 3;
    /** Mods whose tickers were read and can stop at a recipe search without losing or repeating anything. */
    private static final List<String> READ = List.of("nc.processor.", "com.enderio.enderio.content.machines.");

    /** Ends a machine's turn. It carries no trace because it is not a failure. */
    private static final class Waiting extends RuntimeException {
        Waiting() { super("waiting for a recipe", null, false, false); }
    }
    private static final Waiting WAITING = new Waiting();

    public interface Owner { Desk auramchronos$lookups(); }

    /** The recipes of one type, from whichever manager the pack uses. */
    public interface Book { Map<ResourceLocation, ?> auramchronos$recipes(RecipeType<?> type); }

    /** What one machine has asked, for each kind of recipe it uses. */
    public static final class Desk { private final Map<RecipeType<?>, Ask> asks = new HashMap<>(2); }

    private static final class Ask {
        Map<ResourceLocation, Recipe<Container>> catalog;
        Contents contents;
        Map.Entry<ResourceLocation, Recipe<Container>> found;
        boolean pending, answered;
    }

    private static final ClassValue<Boolean> CONVERTED = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            return READ.stream().anyMatch(type.getName()::startsWith);
        }
    };
    private static final Map<Class<?>, Integer> failures = new HashMap<>();
    private static final Map<String, Integer> kept = new TreeMap<>();
    private static BlockEntity ticking;

    private Lookups() {}

    /** Whether a converted machine is ticking on this thread. Anything else searches as it always did. */
    public static boolean busy() { return ticking != null && ticking.getLevel() instanceof ServerLevel world && world.getServer().isSameThread(); }

    static Map<String, Integer> refusals() { return kept; }
    static void forget() { failures.clear(); }

    /** What each plain item cooks into, for one set of recipes. Every furnace shares it. */
    private static final class Menu {
        final Map<ResourceLocation, Recipe<Container>> recipes;
        final boolean plain;
        final Map<Item, Optional<Map.Entry<ResourceLocation, Recipe<Container>>>> dishes = new HashMap<>();

        Menu(Map<ResourceLocation, Recipe<Container>> recipes) {
            this.recipes = recipes;
            plain = recipes.values().stream().allMatch(recipe -> COOKING.get(recipe.getClass()));
        }
    }

    // A recipe with a rule of its own may depend on more than the item.
    private static final ClassValue<Boolean> COOKING = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) { return type == SmeltingRecipe.class || type == BlastingRecipe.class || type == SmokingRecipe.class; }
    };
    private static final Map<RecipeType<?>, Menu> MENUS = new HashMap<>();

    // Null when this furnace has to look for itself.
    private static Optional<Map.Entry<ResourceLocation, Recipe<Container>>> dish(Map<ResourceLocation, Recipe<Container>> recipes, RecipeType<?> type, Container input, Level level) {
        var stack = input.getItem(0);
        if (stack.isEmpty() || stack.getTag() != null) return null;
        var menu = MENUS.get(type);
        if (menu == null || menu.recipes != recipes) MENUS.put(type, menu = new Menu(recipes));
        if (!menu.plain) return null;
        var known = menu.dishes.get(stack.getItem());
        if (known != null) return known;
        Optional<Map.Entry<ResourceLocation, Recipe<Container>>> found = Optional.empty();
        for (var entry : recipes.entrySet()) if (entry.getValue().matches(input, level)) {
            found = Optional.of(Map.entry(entry.getKey(), entry.getValue()));
            break;
        }
        menu.dishes.put(stack.getItem(), found);
        return found;
    }

    /** Runs one machine's turn, and lets it end early at a search that is still out. */
    public static void turn(BlockEntity machine, Runnable tick) {
        if (!CONVERTED.get(machine.getClass()) && !(machine instanceof AbstractFurnaceBlockEntity) || !(machine.getLevel() instanceof ServerLevel)) {
            tick.run();
            return;
        }
        var outer = ticking;
        ticking = machine;
        try {
            tick.run();
        } catch (Waiting ignored) {
            // The answer lands before a later turn, which starts over from the machine's untouched state.
        } finally {
            ticking = outer;
        }
    }

    /** Answers the search, or returns the original result when this is not a machine we handle. */
    @SuppressWarnings("unchecked")
    public static <Result> Result find(Map<ResourceLocation, ?> catalog, RecipeType<?> type, Container input, Level level, ResourceLocation last,
                                       java.util.function.Function<Map.Entry<ResourceLocation, Recipe<Container>>, Result> wrap,
                                       java.util.function.Supplier<Result> original) {
        var machine = ticking;
        if (machine == null || level != machine.getLevel() || catalog.size() < WORTH_ASKING) return original.get();
        var world = (ServerLevel) level;
        var runtime = Chronos.owner(world.getServer());
        if (runtime == null || runtime.workers() == 0 || !MachineEngine.allows(world.getServer(), FAMILY)) return original.get();
        var recipes = (Map<ResourceLocation, Recipe<Container>>) catalog;
        if (machine instanceof AbstractFurnaceBlockEntity) {
            var dish = dish(recipes, type, input, level);
            return dish == null ? original.get() : wrap.apply(dish.orElse(null));
        }
        // The game tries the recipe that matched last time before it searches. So does this.
        var previous = last == null ? null : recipes.get(last);
        if (previous != null && previous.matches(input, level)) return wrap.apply(Map.entry(last, previous));
        var ask = ((Owner) machine).auramchronos$lookups().asks.computeIfAbsent(type, ignored -> new Ask());
        if (ask.catalog == recipes && ask.contents != null && ask.contents.same(input)) {
            if (ask.pending) throw WAITING;
            if (ask.answered && (ask.found == null || ask.found.getValue().matches(input, level))) return wrap.apply(ask.found);
        }
        if (failures.getOrDefault(machine.getClass(), 0) >= FAILURE_LIMIT) return original.get();
        var contents = Contents.of(input);
        if (contents == null) {
            kept.merge(input.getClass().getName(), 1, Integer::sum);
            return original.get();
        }
        ask(runtime, world, machine, ask, recipes, contents);
        throw WAITING;
    }

    private static void ask(Chronos runtime, ServerLevel world, BlockEntity machine, Ask ask, Map<ResourceLocation, Recipe<Container>> recipes, Contents contents) {
        ask.catalog = recipes;
        ask.contents = contents;
        ask.found = null;
        ask.answered = false;
        ask.pending = true;
        var pos = machine.getBlockPos();
        int now = world.getServer().getTickCount();
        var area = Chronos.area(world, pos);
        runtime.lane().request(new PredictionLane.Priority(area, now, 0, Chronos.distance(world, pos), SOURCE), now, Lookups::search,
                () -> new Question(recipes, contents.frozen), answer -> {
            // A newer question about newer contents has already replaced this one.
            if (ask.contents != contents) return;
            ask.pending = false;
            if (answer.failure() == null) {
                failures.remove(machine.getClass());
                ask.answered = true;
                ask.found = answer.value().entry;
            } else if (!answer.failure().equals("closed") && failures.merge(machine.getClass(), 1, Integer::sum) == FAILURE_LIMIT)
                com.mojang.logging.LogUtils.getLogger().error("Chronos returned {} to its own recipe search: {}", machine.getClass().getName(), answer.failure());
        });
    }

    private record Question(Map<ResourceLocation, Recipe<Container>> recipes, Container input) {}
    private record Found(Map.Entry<ResourceLocation, Recipe<Container>> entry) {}

    // The same scan the game runs, in the same order, over a private copy. No recipe here needs the level.
    private static Found search(Question question) {
        for (var entry : question.recipes.entrySet()) if (entry.getValue().matches(question.input, null)) return new Found(Map.entry(entry.getKey(), entry.getValue()));
        return new Found(null);
    }

    /** A copy of a machine's recipe input, and the test for whether the machine still holds the same. */
    private record Contents(Container frozen, List<ItemStack> items, List<FluidStack> fluids) {
        private static final MethodHandle NC_FLUID = handle("nc.processor.ProcessorInputs", "setFluid", void.class, int.class, FluidStack.class);
        private static final MethodHandle NC_READ = handle("nc.processor.ProcessorInputs", "fluid", FluidStack.class, int.class);
        private static final MethodHandle NC_TANKS = handle("nc.processor.ProcessorInputs", "fluidCount", int.class);

        static Contents of(Container live) {
            var items = new ArrayList<ItemStack>(live.getContainerSize());
            for (int slot = 0; slot < live.getContainerSize(); slot++) items.add(live.getItem(slot).copy());
            try {
                var fluids = fluids(live);
                for (int tank = 0; tank < fluids.size(); tank++) fluids.set(tank, fluids.get(tank).copy());
                Container frozen;
                if (live.getClass().getName().equals("nc.processor.ProcessorInputs") && NC_FLUID != null) {
                    var maker = live.getClass().getConstructor(int.class, int.class);
                    frozen = (Container) maker.newInstance(items.size(), fluids.size());
                    for (int tank = 0; tank < fluids.size(); tank++) NC_FLUID.invoke(frozen, tank, fluids.get(tank));
                } else if (live.getClass().isRecord()) {
                    return record(live);
                } else if (live.getClass() == SimpleContainer.class) frozen = new SimpleContainer(items.size());
                else return null;
                for (int slot = 0; slot < items.size(); slot++) frozen.setItem(slot, items.get(slot));
                return new Contents(frozen, items, fluids);
            } catch (Throwable problem) {
                return null;
            }
        }

        // Many machines describe their input as a record of stacks. Its parts are copied one by one.
        private static Contents record(Container live) throws Throwable {
            var parts = live.getClass().getRecordComponents();
            var values = new Object[parts.length];
            var types = new Class<?>[parts.length];
            var items = new ArrayList<ItemStack>();
            for (int index = 0; index < parts.length; index++) {
                types[index] = parts[index].getType();
                parts[index].getAccessor().setAccessible(true);
                var value = parts[index].getAccessor().invoke(live);
                if (value instanceof ItemStack stack) items.add((ItemStack) (values[index] = stack.copy()));
                else if (value instanceof List<?> list && list.stream().allMatch(ItemStack.class::isInstance)) {
                    var copies = list.stream().map(stack -> ((ItemStack) stack).copy()).toList();
                    items.addAll(copies);
                    values[index] = copies;
                } else if (value == null || types[index].isPrimitive() || value instanceof Enum<?> || value instanceof Number || types[index].isRecord()) values[index] = value;
                else return null;
            }
            var maker = live.getClass().getDeclaredConstructor(types);
            maker.setAccessible(true);
            return new Contents((Container) maker.newInstance(values), items, List.of());
        }

        private static List<FluidStack> fluids(Container container) throws Throwable {
            if (NC_READ == null || !container.getClass().getName().equals("nc.processor.ProcessorInputs")) return new ArrayList<>(0);
            int size = (int) NC_TANKS.invoke(container);
            var fluids = new ArrayList<FluidStack>(size);
            for (int tank = 0; tank < size; tank++) fluids.add((FluidStack) NC_READ.invoke(container, tank));
            return fluids;
        }

        boolean same(Container live) {
            if (live.getClass() != frozen.getClass()) return false;
            try {
                if (live.getClass().isRecord()) return parts(live);
                if (live.getContainerSize() != items.size()) return false;
                for (int slot = 0; slot < items.size(); slot++) if (!same(items.get(slot), live.getItem(slot))) return false;
                var now = fluids(live);
                for (int tank = 0; tank < now.size(); tank++) if (!now.get(tank).isFluidStackIdentical(fluids.get(tank))) return false;
                return true;
            } catch (Throwable problem) {
                return false;
            }
        }

        private static final ClassValue<java.lang.reflect.Method[]> PARTS = new ClassValue<>() {
            @Override protected java.lang.reflect.Method[] computeValue(Class<?> type) {
                var parts = java.util.Arrays.stream(type.getRecordComponents()).map(java.lang.reflect.RecordComponent::getAccessor).toArray(java.lang.reflect.Method[]::new);
                for (var part : parts) part.setAccessible(true);
                return parts;
            }
        };

        // The stacks a record holds now, compared in place with the ones that were copied from it.
        private boolean parts(Container live) throws ReflectiveOperationException {
            int slot = 0;
            for (var part : PARTS.get(live.getClass())) {
                var value = part.invoke(live);
                if (value instanceof ItemStack stack) {
                    if (slot >= items.size() || !same(items.get(slot++), stack)) return false;
                } else if (value instanceof List<?> list) for (var entry : list)
                    if (slot >= items.size() || !same(items.get(slot++), (ItemStack) entry)) return false;
            }
            return slot == items.size();
        }

        private static boolean same(ItemStack left, ItemStack right) {
            CompoundTag tag = left.getTag();
            return left.getItem() == right.getItem() && left.getCount() == right.getCount() && Objects.equals(tag, right.getTag());
        }

        private static MethodHandle handle(String owner, String name, Class<?> result, Class<?>... arguments) {
            try {
                var type = Class.forName(owner);
                return MethodHandles.privateLookupIn(type, MethodHandles.lookup()).findVirtual(type, name, MethodType.methodType(result, arguments));
            } catch (ReflectiveOperationException | LinkageError absent) {
                return null;
            }
        }
    }
}
