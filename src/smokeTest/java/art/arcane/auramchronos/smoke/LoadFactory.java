package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Thermal;
import cofh.lib.api.StorageGroup;
import cofh.lib.common.fluid.ManagedTankInv;
import cofh.lib.common.inventory.ManagedItemInv;
import cofh.thermal.lib.util.managers.IRecipeManager;
import cofh.thermal.lib.util.recipes.IMachineInventory;
import cofh.thermal.lib.util.recipes.internal.IMachineRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/** Every Thermal processor, spread over many chunks and fed a different real recipe after each run. */
final class LoadFactory {
    static final List<String> TYPES = List.of("furnace", "press", "pulverizer", "smelter", "sawmill", "insolator", "centrifuge",
            "pyrolyzer", "crucible", "chiller", "refinery", "bottler", "brewer", "crystallizer");
    private static final int PER_CHUNK = 28, FLOOR = LoadArena.FLOOR;

    private final Map<String, List<IMachineRecipe>> recipes = new HashMap<>();
    private final Map<BlockEntity, Unit> index = new IdentityHashMap<>();
    final List<Unit> units = new ArrayList<>();
    final Map<Item, Long> supplied = new HashMap<>(), used = new HashMap<>(), made = new HashMap<>(), collected = new HashMap<>();
    final List<String> faults = new ArrayList<>();
    // Broken machines drop inputs and outputs together. These are matched to whichever side is short.
    final List<ItemStack> dropped = new ArrayList<>();
    final int groups;
    final int[] crafts;

    static final class Unit {
        Thermal.Station machine;
        final BlockPos pos;
        final String type;
        final int group;
        int next, idle;
        IMachineRecipe work;
        final Item[] kinds;
        final int[] counts;
        Unit(Thermal.Station machine, BlockPos pos, String type, int group, int next) {
            this.machine = machine;
            this.pos = pos;
            this.type = type;
            this.group = group;
            this.next = next;
            kinds = new Item[items().getInputSlots().size()];
            counts = new int[kinds.length + items().getOutputSlots().size()];
        }
        ManagedItemInv items() { return (ManagedItemInv) machine.getItemInv(); }
        ManagedTankInv tanks() { return (ManagedTankInv) machine.getTankInv(); }
        /** Whether it has used up what it was given. A die or a cast is not used up and stays behind. */
        boolean done() {
            if (work == null) return true;
            var slots = items().getInputSlots();
            for (int slot = 0; slot < work.getInputItems().size(); slot++) if (slots.get(slot).getCount() < work.getInputItems().get(slot).getCount()) return true;
            var tanks = tanks().getInputTanks();
            for (int tank = 0; tank < work.getInputFluids().size(); tank++) if (tanks.get(tank).getAmount() < work.getInputFluids().get(tank).getAmount()) return true;
            return false;
        }
    }

    LoadFactory(int count) {
        groups = (count + PER_CHUNK - 1) / PER_CHUNK;
        crafts = new int[groups];
        for (var type : TYPES) recipes.put(type, choose(type));
    }

    // Real recipes with plain inputs. Every machine of a type walks the same list from its own starting point.
    private static List<IMachineRecipe> choose(String type) {
        try {
            var name = Character.toUpperCase(type.charAt(0)) + type.substring(1);
            var manager = (IRecipeManager) Class.forName("cofh.thermal.core.util.managers.machine." + name + "RecipeManager")
                    .getMethod("instance").invoke(null);
            var found = new ArrayList<IMachineRecipe>();
            for (var recipe : manager.getRecipeList()) {
                if (recipe.getInputItems().stream().anyMatch(stack -> stack.hasTag() || stack.isEmpty() || stack.getCount() > 16)) continue;
                if (recipe.getInputFluids().stream().anyMatch(stack -> stack.hasTag() || stack.getAmount() > 2000)) continue;
                if (recipe.getInputItems().isEmpty() && recipe.getInputFluids().isEmpty()) continue;
                found.add(recipe);
            }
            found.sort(java.util.Comparator.comparing(recipe -> recipe.getInputItems() + ":" + recipe.getInputFluids().stream().map(FluidStack::getTranslationKey).toList()));
            Collections.shuffle(found, new Random(31));
            if (found.isEmpty()) throw new AssertionError("No plain recipe for " + type);
            return List.copyOf(found.subList(0, Math.min(32, found.size())));
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError(type, missing);
        }
    }

    /** The first few groups stand alone. A chunk only unloads when nothing near it is kept loaded. */
    static final int ALONE = 3;

    static ChunkPos chunk(BlockPos corner, int group) {
        if (group < ALONE) return new ChunkPos(corner.getX() >> 4, (corner.getZ() >> 4) - 16 - group * 8);
        return new ChunkPos((corner.getX() >> 4) + group % 12 * 2, (corner.getZ() >> 4) + group / 12 * 2);
    }

    void build(ServerLevel world, BlockPos corner, int count) {
        for (int unit = 0; unit < count; unit++) {
            var home = chunk(corner, unit / PER_CHUNK);
            int place = unit % PER_CHUNK;
            var pos = new BlockPos(home.getMinBlockX() + 1 + place % 7 * 2, FLOOR + place / 7 % 2 * 2, home.getMinBlockZ() + 2 + place / 14 * 4);
            var type = TYPES.get(unit % TYPES.size());
            var machine = place(world, pos, type);
            var entity = (BlockEntity) machine;
            var added = new Unit(machine, pos, type, unit / PER_CHUNK, unit);
            units.add(added);
            index.put(entity, added);
        }
    }

    private static Thermal.Station place(ServerLevel world, BlockPos pos, String type) {
        world.setBlock(pos, BuiltInRegistries.BLOCK.get(new ResourceLocation("thermal", "machine_" + type)).defaultBlockState(), 2);
        var machine = (Thermal.Station) world.getBlockEntity(pos);
        install(machine, "upgrade_augment_3");
        for (int speed = 0; speed < 3; speed++) install(machine, "machine_speed_augment");
        return machine;
    }

    /** Breaks machines while they wait for an answer, picks up what they drop and puts another type in each place. */
    int replace(ServerLevel world, int first, int count) {
        int waiting = 0;
        for (int index = first; index < first + count; index++) {
            var unit = units.get(index);
            if (((art.arcane.auramchronos.MachineEngine.Access) unit.machine).auramchronos$interval() != null) waiting++;
            this.index.remove(unit.machine);
            world.destroyBlock(unit.pos, true);
            for (var drop : world.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(unit.pos).inflate(3))) {
                var stack = drop.getItem();
                if (supplied.containsKey(stack.getItem()) || made.containsKey(stack.getItem())) dropped.add(stack.copy());
                drop.discard();
            }
            var type = TYPES.get((TYPES.indexOf(unit.type) + 1 + index) % TYPES.size());
            var other = new Unit(place(world, unit.pos, type), unit.pos, type, unit.group, unit.next + 7);
            units.set(index, other);
            this.index.put((BlockEntity) other.machine, other);
        }
        return waiting;
    }

    /** Recipes are new objects after a reload. The factory feeds itself from the current ones. */
    void reloaded() { for (var type : TYPES) recipes.put(type, choose(type)); }

    /** Finds the machines again after their chunks were unloaded. */
    void rebind(ServerLevel world) {
        index.clear();
        for (var unit : units) {
            unit.machine = (Thermal.Station) world.getBlockEntity(unit.pos);
            index.put((BlockEntity) unit.machine, unit);
        }
    }

    ChunkPos home(int group) { return new ChunkPos(units.get(group * PER_CHUNK).pos); }

    private static void install(Thermal.Station machine, String augment) {
        if (!((EngineThermalReplay.Upgrade) machine).chronosSmoke$install(new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("thermal", augment)))))
            throw new AssertionError("Rejected " + augment + " in " + machine);
    }

    private static void count(Map<Item, Long> book, ItemStack stack) {
        if (!stack.isEmpty()) book.merge(stack.getItem(), (long) stack.getCount(), Long::sum);
    }

    /** Stands in for the pipes: empties outputs and offers the next recipe to each machine that ran dry. */
    void feed(boolean supply) {
        for (var unit : units) {
            boolean idle = !unit.done() && !unit.machine.auramchronos$active() && unit.machine.getEnergyStorage().getEnergyStored() >= unit.machine.auramchronos$rate();
            unit.idle = idle ? unit.idle + 1 : 0;
            if (!unit.done()) continue;
            unit.work = null;
            for (var slot : unit.items().getInputSlots()) if (!slot.isEmpty()) {
                supplied.merge(slot.getItemStack().getItem(), -(long) slot.getCount(), Long::sum);
                slot.setItemStack(ItemStack.EMPTY);
            }
            for (var tank : unit.tanks().getInputTanks()) if (!tank.isEmpty()) tank.clear();
            for (var slot : unit.items().getOutputSlots()) if (!slot.isEmpty()) {
                count(collected, slot.getItemStack());
                slot.setItemStack(ItemStack.EMPTY);
            }
            for (var tank : unit.tanks().getOutputTanks()) if (!tank.isEmpty()) tank.clear();
            if (!supply) continue;
            var options = recipes.get(unit.type);
            var recipe = options.get(unit.next++ % options.size());
            unit.work = recipe;
            var slots = unit.items().getInputSlots();
            for (int slot = 0; slot < recipe.getInputItems().size(); slot++) {
                var stack = new ItemStack(recipe.getInputItems().get(slot).getItem(), recipe.getInputItems().get(slot).getCount());
                count(supplied, stack);
                slots.get(slot).setItemStack(stack);
            }
            var tanks = unit.tanks().getInputTanks();
            for (int tank = 0; tank < recipe.getInputFluids().size(); tank++) {
                var fluid = recipe.getInputFluids().get(tank);
                tanks.get(tank).fill(new FluidStack(fluid, fluid.getAmount()), FluidAction.EXECUTE);
            }
            unit.machine.getEnergyStorage().setEnergyStored(unit.machine.getEnergyStorage().getMaxEnergyStored());
        }
    }

    /** Machines that have had work and power for a while and still do nothing. */
    List<String> stuck(int turns) {
        var found = new TreeMap<String, Integer>();
        for (var unit : units) if (unit.idle > turns) found.merge(unit.type + " with " + unit.items().getInputSlots().stream().map(slot -> slot.getItemStack().toString()).toList()
                + unit.tanks().getInputTanks().stream().map(tank -> tank.getFluidStack().getTranslationKey()).toList(), 1, Integer::sum);
        return found.entrySet().stream().map(entry -> entry.getValue() + " machines stopped: " + entry.getKey()).toList();
    }

    /** Empties every input, so a phase starts without work left over from the one before. */
    void drain() {
        for (var unit : units) {
            for (var slot : unit.items().getInputSlots()) if (!slot.isEmpty()) {
                supplied.merge(slot.getItemStack().getItem(), -(long) slot.getCount(), Long::sum);
                slot.setItemStack(ItemStack.EMPTY);
            }
            for (var tank : unit.tanks().getInputTanks()) if (!tank.isEmpty()) tank.clear();
            unit.work = null;
        }
    }

    // A chunk that comes back brings new machine objects, and they may finish a craft before the lab looks at them again.
    private Unit owner(Object machine) {
        var known = index.get(machine);
        if (known != null) return known;
        for (var unit : units) if (unit.pos.equals(((BlockEntity) machine).getBlockPos())) {
            unit.machine = (Thermal.Station) machine;
            index.put((BlockEntity) machine, unit);
            return unit;
        }
        return null;
    }

    void beforeFinish(Object machine) {
        var unit = owner(machine);
        if (unit == null) return;
        int index = 0;
        for (var slot : unit.items().getInputSlots()) {
            unit.kinds[index] = slot.getItemStack().getItem();
            unit.counts[index++] = slot.getCount();
        }
        for (var slot : unit.items().getOutputSlots()) unit.counts[index++] = slot.getCount();
    }

    /** Checks one craft: the inputs match a recipe, and what appeared is what that recipe can make. */
    void afterFinish(Object machine, Object finished) {
        var recipe = (IMachineRecipe) finished;
        var unit = owner(machine);
        if (unit == null) return;
        if (recipe == null) {
            // Its inputs were taken away during the run, so it stopped instead of crafting.
            for (int slot = 0; slot < unit.kinds.length; slot++)
                if (unit.counts[slot] != unit.items().getInputSlots().get(slot).getCount()) fault(unit, "used inputs without a recipe");
            return;
        }
        crafts[unit.group]++;
        var taken = new HashMap<Item, Integer>();
        for (int slot = 0; slot < unit.kinds.length; slot++) {
            int gone = unit.counts[slot] - unit.items().getInputSlots().get(slot).getCount();
            if (gone > 0) {
                taken.merge(unit.kinds[slot], gone, Integer::sum);
                used.merge(unit.kinds[slot], (long) gone, Long::sum);
            }
        }
        for (var need : recipe.getInputItems())
            if (taken.getOrDefault(need.getItem(), 0) > need.getCount()) fault(unit, "took " + taken + " for " + recipe.getInputItems());
        var chances = recipe.getOutputItemChances((IMachineInventory) machine);
        var products = recipe.getOutputItems((IMachineInventory) machine);
        for (int slot = 0; slot < unit.items().getOutputSlots().size(); slot++) {
            var now = unit.items().getOutputSlots().get(slot).getItemStack();
            int grown = now.getCount() - unit.counts[unit.kinds.length + slot];
            if (grown == 0) continue;
            int limit = 0;
            for (int output = 0; output < products.size(); output++)
                if (products.get(output).is(now.getItem())) limit += products.get(output).getCount() * (int) Math.ceil(Math.max(1, chances.get(output)));
            if (grown < 0 || grown > limit) fault(unit, "made " + grown + " " + now.getItem() + ", at most " + limit);
            made.merge(now.getItem(), (long) grown, Long::sum);
        }
    }

    /** The contents of every machine, for comparing the world after a cold start with the one that was saved. */
    static net.minecraft.nbt.CompoundTag contents(ServerLevel world, List<BlockPos> places) {
        var tag = new net.minecraft.nbt.CompoundTag();
        for (var pos : places) {
            var machine = world.getBlockEntity(pos);
            if (machine == null) throw new AssertionError("No machine at " + pos);
            tag.put(Long.toString(pos.asLong()), machine.saveWithoutMetadata());
        }
        return tag;
    }

    private void fault(Unit unit, String text) { if (faults.size() < 20) faults.add(unit.type + ": " + text); }

    /** Everything supplied is still in a machine or was used by a craft. Everything made is in a machine or was collected. */
    List<String> balance() {
        var inputs = new HashMap<Item, Long>();
        var outputs = new HashMap<Item, Long>();
        for (var unit : units) {
            for (var slot : unit.items().getInputSlots()) count(inputs, slot.getItemStack());
            for (var slot : unit.items().getOutputSlots()) count(outputs, slot.getItemStack());
        }
        var wrong = new ArrayList<>(faults);
        for (var stack : dropped) {
            var item = stack.getItem();
            long missing = supplied.getOrDefault(item, 0L) - inputs.getOrDefault(item, 0L) - used.getOrDefault(item, 0L);
            long input = Math.max(0, Math.min(missing, stack.getCount()));
            if (input > 0) inputs.merge(item, input, Long::sum);
            if (stack.getCount() > input) outputs.merge(item, stack.getCount() - input, Long::sum);
        }
        compare(wrong, "input", supplied, inputs, used);
        compare(wrong, "output", made, outputs, collected);
        return wrong;
    }

    private static void compare(List<String> wrong, String side, Map<Item, Long> entered, Map<Item, Long> held, Map<Item, Long> left) {
        var items = new java.util.HashSet<>(entered.keySet());
        items.addAll(held.keySet());
        items.addAll(left.keySet());
        for (var item : items) {
            long in = entered.getOrDefault(item, 0L), out = held.getOrDefault(item, 0L) + left.getOrDefault(item, 0L);
            if (in != out) wrong.add(side + " " + item + ": " + in + " entered, " + out + " accounted for");
        }
    }
}
