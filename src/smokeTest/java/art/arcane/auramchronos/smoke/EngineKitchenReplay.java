package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;
import vectorwing.farmersdelight.common.block.entity.SkilletBlockEntity;
import vectorwing.farmersdelight.common.block.entity.StoveBlockEntity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EngineKitchenReplay {
    private static final BlockPos BASE = new BlockPos(322, 240, 11);
    private final List<BlockEntity> machines = new ArrayList<>();
    private final List<Observation> reference = new ArrayList<>();
    private final int[] visits = new int[3];
    private final List<String> drops = new ArrayList<>();
    private CookingPotBlockEntity pot;
    private StoveBlockEntity stove;
    private int bodies;

    private record Observation(List<CompoundTag> state, List<String> drops) {}

    @SubscribeEvent public void emitted(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ItemEntity item && item.getY() >= 240 && item.getY() < 243
                && item.blockPosition().distManhattan(BASE) <= 10) drops.add(item.getItem().toString());
    }

    void visit(BlockEntity machine, boolean body) {
        int slot = machines.indexOf(machine);
        if (slot < 0) return;
        if (body) bodies++;
        else visits[slot]++;
    }

    private BlockEntity place(ServerLevel world, String name) {
        var pos = BASE.east(3 * machines.size());
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("farmersdelight", name));
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos.above(), Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos.below(2), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(pos.below(), Blocks.CAMPFIRE.defaultBlockState());
        var state = block.defaultBlockState();
        if (name.equals("stove")) state = state.setValue(BlockStateProperties.LIT, true);
        world.setBlockAndUpdate(pos, state);
        var owner = world.getBlockEntity(pos);
        machines.add(owner);
        return owner;
    }

    void before(ServerLevel world, int turn) {
        if (turn == 1) {
            machines.clear();
            bodies = 0;
            Arrays.fill(visits, 0);
            pot = (CookingPotBlockEntity) place(world, "cooking_pot");
            stove = (StoveBlockEntity) place(world, "stove");
            var skillet = (SkilletBlockEntity) place(world, "skillet");
            pot.getInventory().setStackInSlot(0, new ItemStack(Items.BROWN_MUSHROOM));
            pot.getInventory().setStackInSlot(1, new ItemStack(Items.RED_MUSHROOM));
            for (int slot : new int[] {0, 5}) {
                var food = new ItemStack(slot == 0 ? Items.BEEF : Items.CHICKEN);
                var recipe = stove.getMatchingRecipe(new SimpleContainer(food), slot).orElseThrow();
                if (!stove.addItem(food, recipe, slot)) throw new AssertionError("stove insertion");
            }
            skillet.addItemToCook(new ItemStack(Items.PORKCHOP), FakePlayerFactory.getMinecraft(world));
            for (int index = 0; index < machines.size(); index++) {
                var owner = machines.get(index);
                var state = owner.saveWithoutMetadata();
                if (index == 0) state.put("Container", new ItemStack(Items.AIR, 0).save(new CompoundTag()));
                else if (index == 1) state.putIntArray("CookingTotalTimes", new int[] {75, 0, 0, 0, 0, 90});
                else {
                    state.put("Skillet", new ItemStack(Items.AIR, 0).save(new CompoundTag()));
                    state.putInt("CookTimeTotal", 110);
                }
                owner.load(state);
            }
            drops.clear();
            MinecraftForge.EVENT_BUS.register(this);
        }
        if (turn == 38 || turn == 49) {
            for (int index = 0; index < machines.size(); index++) {
                var pos = machines.get(index).getBlockPos().below(index == 1 ? 0 : 1);
                world.setBlockAndUpdate(pos, world.getBlockState(pos).setValue(BlockStateProperties.LIT, turn == 49));
            }
        }
        if (turn == 165) {
            var potato = new ItemStack(Items.POTATO);
            if (!stove.addItem(potato, stove.getMatchingRecipe(new SimpleContainer(potato), 3).orElseThrow(), 3))
                throw new AssertionError("stove refill");
        }
        if (turn == 166) world.setBlockAndUpdate(stove.getBlockPos().above(), Blocks.STONE.defaultBlockState());
        if (turn == 260) pot.getInventory().setStackInSlot(7, new ItemStack(Items.BOWL));
    }

    void after(int turn, boolean enabled) {
        var snapshot = new Observation(machines.stream().map(owner -> owner.saveWithoutMetadata().copy()).toList(), List.copyOf(drops));
        if (!enabled) reference.add(snapshot);
        else if (!reference.get(turn - 1).equals(snapshot)) throw new AssertionError("Kitchen turn " + turn + ": "
                + reference.get(turn - 1) + " vs " + snapshot + counts());
        if (turn == 250 && !pot.getMeal().is(Items.MUSHROOM_STEW)) throw new AssertionError("unserved meal " + snapshot);
        if (turn == 49 && snapshot.state.get(1).getIntArray("CookingTimes")[0] != 38)
            throw new AssertionError("Stove clock on relight " + snapshot);
        if (turn != 404) return;
        MinecraftForge.EVENT_BUS.unregister(this);
        if (!pot.getInventory().getStackInSlot(8).is(Items.MUSHROOM_STEW) || !pot.getMeal().isEmpty()
                || drops.size() != 4) throw new AssertionError("kitchen products " + snapshot);
        if (enabled ? bodies != 0 || Arrays.stream(visits).anyMatch(count -> count < 1 || count > 30)
                : bodies != 404 * visits.length - 11 || !Arrays.equals(visits, new int[] {404, 393, 404}))
            throw new AssertionError(counts());
    }

    String counts() { return " kitchen=" + Arrays.toString(visits) + " kitchenBodies=" + bodies; }
}
