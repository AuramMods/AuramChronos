package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class EngineCookingReplay {
    private final List<BlockEntity> machines = new ArrayList<>();
    private final List<List<CompoundTag>> reference = new ArrayList<>();
    private final int[] visits = new int[10], bodies = new int[10];
    private AbstractFurnaceBlockEntity steady, nearly, smoker, blast, blocked, remainder, cold, modded;
    private ItemStack product;
    private String recipeId;
    private final List<String> vapor = new ArrayList<>(), originalVapor = new ArrayList<>();
    private int currentTurn;
    private CampfireBlockEntity fire, soul;
    private CookingReplay.Events callbacks;
    private int experience;

    private BlockEntity place(ServerLevel world, Block block, boolean lit) {
        var pos = new BlockPos(321 + machines.size(), 225, 2);
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(pos, block.defaultBlockState().setValue(AbstractFurnaceBlock.LIT, lit));
        var machine = world.getBlockEntity(pos);
        machines.add(machine);
        return machine;
    }

    private AbstractFurnaceBlockEntity oven(ServerLevel world, Block block, Item item, int burn, int progress, int duration) {
        var machine = (AbstractFurnaceBlockEntity) place(world, block, burn > 0);
        machine.setItem(0, new ItemStack(item));
        var state = machine.saveWithoutMetadata();
        state.putInt("BurnTime", burn);
        state.putInt("CookTime", progress);
        state.putInt("CookTimeTotal", duration);
        machine.load(state);
        return machine;
    }

    private void packRecipe(ServerLevel world) {
        var manager = world.getRecipeManager();
        for (var recipe : manager.getAllRecipesFor(RecipeType.SMELTING).stream()
                .filter(entry -> entry.getClass() == SmeltingRecipe.class && !entry.getId().getNamespace().equals("minecraft"))
                .sorted(java.util.Comparator.comparing(entry -> entry.getId().toString())).toList()) {
            var inputs = recipe.getIngredients().get(0).getItems();
            if (inputs.length == 0 || inputs[0].hasTag() || recipe.getCookingTime() < 20 || recipe.getCookingTime() > 400) continue;
            var container = new SimpleContainer(inputs[0].copy(), ItemStack.EMPTY, ItemStack.EMPTY);
            var match = manager.getRecipeFor(RecipeType.SMELTING, container, world).orElse(null);
            if (match == null || !match.getId().equals(recipe.getId())) continue;
            product = recipe.assemble(container, world.registryAccess());
            if (product.isEmpty()) continue;
            recipeId = recipe.getId().toString();
            modded = oven(world, Blocks.FURNACE, inputs[0].getItem(), 500, 0, recipe.getCookingTime());
            return;
        }
        throw new AssertionError("No pack smelting input");
    }

    void vapor(BlockPos pos, boolean active) {
        if (pos.getY() != 225 || pos.getZ() != 2) return;
        int index = pos.getX() - 321;
        if (index < 0 || index >= machines.size()) return;
        EngineReplay.effect(machines.get(index), active ? "vaporOn" : "vaporStop");
        if (active) vapor.add(currentTurn + ":" + index);
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        currentTurn = turn;
        if (turn == 1) {
            machines.clear();
            vapor.clear();
            Arrays.fill(visits, 0);
            Arrays.fill(bodies, 0);
            steady = oven(world, Blocks.FURNACE, Items.IRON_ORE, 180, 0, 200);
            nearly = oven(world, Blocks.FURNACE, Items.IRON_ORE, 300, 170, 200);
            smoker = oven(world, Blocks.SMOKER, Items.PORKCHOP, 0, 0, 100);
            smoker.setItem(1, new ItemStack(Items.COAL));
            blast = oven(world, Blocks.BLAST_FURNACE, Items.IRON_ORE, 100, 0, 100);
            blast.setItem(1, new ItemStack(Items.COAL));
            blocked = oven(world, Blocks.FURNACE, Items.IRON_ORE, 300, 75, 200);
            blocked.setItem(2, new ItemStack(Items.IRON_INGOT, 64));
            remainder = oven(world, Blocks.FURNACE, Items.WET_SPONGE, 0, 0, 200);
            remainder.setItem(1, new ItemStack(Items.LAVA_BUCKET));
            fire = (CampfireBlockEntity) place(world, Blocks.CAMPFIRE, true);
            soul = (CampfireBlockEntity) place(world, Blocks.SOUL_CAMPFIRE, true);
            fire.placeFood(null, new ItemStack(Items.BEEF), 65);
            fire.placeFood(null, new ItemStack(Items.CHICKEN), 93);
            soul.placeFood(null, new ItemStack(Items.PORKCHOP), 120);
            cold = oven(world, Blocks.FURNACE, Items.IRON_ORE, 0, 0, 200);
            cold.setItem(1, new ItemStack(Items.COAL));
            cold.setItem(2, new ItemStack(Items.IRON_INGOT, 64));
            if (ModList.get().isLoaded("auramatmos")) packRecipe(world);
            for (var machine : machines) {
                if (machine instanceof CampfireBlockEntity) witness.mixed(machine, this, "drop", "cooking", "item output", "idle");
                else if (machine == steady) witness.mixed(machine, this, "smelt", "refill", "sided unblock", "XP", "remainder",
                        recipeId == null ? "minimal" : recipeId);
                else witness.mixed(machine, this, "smelt", "fuel", "completion");
            }
            callbacks = new CookingReplay.Events();
            callbacks.nested = blocked;
            callbacks.denied = smoker.getItem(1);
            MinecraftForge.EVENT_BUS.register(callbacks);
        }
        if (turn == 12 && nearly.saveWithoutMetadata().getInt("CookTime") != 181) throw new AssertionError("before step 12");
        if (turn == 23) blocked.getItem(2).shrink(1);
        if (turn == 36 || turn == 48) world.setBlockAndUpdate(soul.getBlockPos(), soul.getBlockState().setValue(CampfireBlock.LIT, turn == 48));
        if (turn == 87) fire.getItems().set(1, ItemStack.EMPTY);
        if (turn == 150) {
            var output = cold.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElseThrow(AssertionError::new);
            if (output.extractItem(0, 1, true).getCount() != 1 || cold.getItem(2).getCount() != 64
                    || !output.extractItem(0, 1, false).is(Items.IRON_INGOT)) throw new AssertionError("sided furnace output");
        }
        if (turn == 185) steady.setItem(1, new ItemStack(Items.COAL));
        if (turn == 260) blocked.removeItem(2, 2);
        if (turn == 270) blocked.setItem(0, new ItemStack(Items.IRON_ORE));
        if (turn == 285) AbstractFurnaceBlockEntity.serverTick(world, blocked.getBlockPos(), blocked.getBlockState(), blocked);
    }

    void visit(BlockEntity target, boolean body) {
        int index = machines.indexOf(target);
        if (index >= 0) (body ? bodies : visits)[index]++;
    }

    void after(int turn, boolean enabled) {
        if (turn == 149 && (cold.getItem(1).isEmpty() || enabled && visits[8] != 1))
            throw new AssertionError("Unlit, blocked furnace polled" + counts());
        if (turn == 1) {
            MinecraftForge.EVENT_BUS.unregister(callbacks);
            if (callbacks.cancellations != 1 || smoker.getItem(1).getCount() != 1
                    || smoker.saveWithoutMetadata().getInt("BurnTime") != 0 || blocked.saveWithoutMetadata().getInt("BurnTime") != 298)
                throw new AssertionError("Denied fuel or nested step: " + callbacks.cancellations + "/" + blocked.saveWithoutMetadata());
        }
        if (turn == 12 || turn == 29 || turn == 30) {
            int expected = turn == 30 ? 0 : 170 + turn;
            if (nearly.saveWithoutMetadata().getInt("CookTime") != expected || nearly.getItem(2).getCount() != (turn == 30 ? 1 : 0))
                throw new AssertionError("smelt at " + turn + ": " + nearly.saveWithoutMetadata());
        }
        if (turn == 100) {
            var state = steady.saveWithoutMetadata();
            if (state.getInt("BurnTime") != 80 || state.getInt("CookTime") != 100 || enabled && visits[0] != 1)
                throw new AssertionError("stable hundred: " + state + " visits=" + visits[0]);
        }
        if (turn % 13 == 0 || turn == 1 || turn == 29 || turn == 30 || turn == 65 || turn == 99 || turn == 100
                || turn == 179 || turn == 180 || turn == 185 || turn == 200 || turn == 285 || turn == 404) {
            var snapshot = machines.stream().map(machine -> {
                var state = machine.saveWithoutMetadata().copy();
                state.putBoolean("Lit", machine.getBlockState().getValue(AbstractFurnaceBlock.LIT));
                return state;
            }).toList();
            if (!enabled) reference.add(snapshot);
            else {
                var expected = reference.remove(0);
                for (int index = 0; index < machines.size(); index++) if (!expected.get(index).equals(snapshot.get(index)))
                    throw new AssertionError("cooking " + index + " at " + turn + ": " + expected.get(index) + " vs " + snapshot.get(index));
            }
        }
        if (turn != 404) return;
        if (!enabled) originalVapor.addAll(vapor);
        if (enabled && !vapor.equals(originalVapor) || modded != null && (vapor.isEmpty() || !ItemStack.matches(product, modded.getItem(2))))
            throw new AssertionError("Vapor or pack output: " + counts() + " vs " + originalVapor.size());
        if (!cold.getItem(0).isEmpty() || cold.getItem(2).getCount() != 64) throw new AssertionError("Failed to resume after extraction");
        var state = nearly.saveWithoutMetadata();
        var used = state.getCompound("RecipesUsed");
        if (used.size() != 1) throw new AssertionError("Missing recipe: " + used);
        used.putInt(used.getAllKeys().iterator().next(), 10);
        nearly.load(state);
        callbacks.experience = 0;
        MinecraftForge.EVENT_BUS.register(callbacks);
        try {
            var payout = nearly.getBlockPos().above(enabled ? 70 : 60).getCenter();
            var recipes = nearly.getRecipesToAwardAndPopExperience((ServerLevel) nearly.getLevel(), payout);
            if (recipes.size() != 1 || callbacks.experience != 7 || enabled && experience != callbacks.experience)
                throw new AssertionError("Recipe payout " + nearly.saveWithoutMetadata() + ": " + callbacks.experience + " vs 7");
            experience = callbacks.experience;
        } finally {
            MinecraftForge.EVENT_BUS.unregister(callbacks);
        }
        if (!steady.getItem(2).is(Items.IRON_INGOT) || !smoker.getItem(2).is(Items.COOKED_PORKCHOP)
                || !blast.getItem(2).is(Items.IRON_INGOT) || !remainder.getItem(1).is(Items.WATER_BUCKET)
                || !remainder.getItem(2).is(Items.SPONGE) || !fire.getItems().get(0).isEmpty() || !soul.getItems().get(0).isEmpty())
            throw new AssertionError("missing cooking products: " + machines.stream().map(BlockEntity::saveWithoutMetadata).toList());
        for (int index = 0; index < machines.size(); index++) {
            if (enabled ? visits[index] > 20 || bodies[index] > 8 : visits[index] != 404 || bodies[index] < 404)
                throw new AssertionError("cooking ownership " + index + counts());
        }
    }

    String counts() { return " cooking=" + Arrays.toString(visits) + " original=" + Arrays.toString(bodies)
            + " xp=" + experience + " denied=" + callbacks.cancellations + " vapor=" + vapor.size() + " recipe=" + recipeId; }
}
