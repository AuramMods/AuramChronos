package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.api.Quiet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.furnace.FurnaceFuelBurnTimeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.common.util.FakePlayerFactory;

import java.util.List;

final class CookingReplay {
    public static final class Events {
        private ItemStack denied;
        private AbstractFurnaceBlockEntity nested;
        private int cancellations, experience;

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void denyFuel(FurnaceFuelBurnTimeEvent event) {
            if (event.getItemStack() == denied) {
                event.setBurnTime(0);
                cancellations++;
                tick((ServerLevel) nested.getLevel(), nested);
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void count(EntityJoinLevelEvent event) {
            if (event.getEntity() instanceof ExperienceOrb orb && event.getLevel() instanceof ServerLevel world && world.getServer().isSameThread()) {
                experience += orb.getValue();
                event.setCanceled(true);
            }
        }
    }

    static void run(ServerLevel world, BlockPos pos, List<String> observations) {
        var player = FakePlayerFactory.getMinecraft(world);
        world.setBlockAndUpdate(pos.below(), Blocks.HOPPER.defaultBlockState());
        world.setBlockAndUpdate(pos, Blocks.FURNACE.defaultBlockState());
        var machine = (AbstractFurnaceBlockEntity) world.getBlockEntity(pos);
        var hopper = (HopperBlockEntity) world.getBlockEntity(pos.below());
        machine.setItem(0, new ItemStack(Items.IRON_ORE, 17));
        machine.setItem(1, new ItemStack(Items.COAL, 26));
        var handler = machine.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElseThrow(AssertionError::new);
        var menu = (AbstractFurnaceMenu) machine.createMenu(1, player.getInventory(), player);
        tick(world, machine);
        var initial = machine.saveWithoutMetadata();
        var delta = Quiet.advance(new Quiet.Recipe(initial.getShort("BurnTime"), initial.getShort("CookTime"),
                initial.getShort("CookTimeTotal"), 100, 128, true));
        if (delta.steps() != 100) throw new AssertionError("Quiet segment unavailable: " + initial);
        for (int step = 1; step <= 100; step++) tick(world, machine);
        var end = machine.saveWithoutMetadata();
        if (delta.progress() != end.getShort("CookTime") || delta.burn() != end.getShort("BurnTime")) {
            throw new AssertionError("100-step delta " + delta + " vs " + end);
        }
        observations.add("quiet100," + delta);
        for (int step = delta.progress(); step <= initial.getShort("CookTimeTotal"); step++) {
            if (step >= initial.getShort("CookTimeTotal") - 1) {
                observations.add("before," + menu.getBurnProgress() + "," + handler.extractItem(0, 1, true));
                HopperBlockEntity.pushItemsTick(world, pos.below(), hopper.getBlockState(), hopper);
                observations.add("after," + machine.getItem(2) + "," + hopper.getItem(0) + "," + machine.saveWithoutMetadata().get("RecipesUsed"));
            }
            tick(world, machine);
        }
        if (!hopper.getItem(0).is(Items.IRON_INGOT)) throw new AssertionError("Hopper missed completion");
        var locked = hopper.getBlockState().setValue(HopperBlock.ENABLED, false);
        int remaining = hopper.saveWithoutMetadata().getInt("TransferCooldown");
        var countdown = Quiet.countdown(new Quiet.Cooldown(remaining, true, 100, world.getGameTime()));
        for (int call = 0; call < 100; call++) HopperBlockEntity.pushItemsTick(world, pos.below(), locked, hopper);
        if (countdown.steps() != 100 || countdown.remaining() != hopper.saveWithoutMetadata().getInt("TransferCooldown")
                || hopper.getItem(0).getCount() != 1) throw new AssertionError("Locked hopper diverged");
        machine.setItem(2, new ItemStack(Items.IRON_INGOT));
        HopperBlockEntity.pushItemsTick(world, pos.below(), hopper.getBlockState(), hopper);
        observations.add("unlock," + hopper.getItem(0).getCount() + "," + hopper.saveWithoutMetadata().getInt("TransferCooldown"));
        if (hopper.getItem(0).getCount() != 2) throw new AssertionError("Hopper did not wake");
        var events = new Events();
        MinecraftForge.EVENT_BUS.register(events);
        try {
            for (int completion = 1; completion < 10; completion++) {
                var state = machine.saveWithoutMetadata();
                state.putShort("CookTime", (short) (state.getShort("CookTimeTotal") - 1));
                machine.load(state);
                tick(world, machine);
            }
            var recipes = machine.getRecipesToAwardAndPopExperience(world, pos.getCenter());
            if (recipes.size() != 1 || events.experience <= 0) throw new AssertionError("Missing recipe XP: " + recipes);
            var empty = machine.saveWithoutMetadata();
            empty.remove("RecipesUsed");
            empty.putShort("BurnTime", (short) 0);
            machine.load(empty);
            world.setBlockAndUpdate(pos.east(), Blocks.SMOKER.defaultBlockState());
            events.nested = (AbstractFurnaceBlockEntity) world.getBlockEntity(pos.east());
            events.nested.setItem(0, new ItemStack(Items.BEEF));
            events.nested.setItem(1, new ItemStack(Items.COAL));
            tick(world, events.nested);
            events.denied = machine.getItem(1);
            int count = events.denied.getCount();
            tick(world, machine);
            if (events.cancellations != 1 || machine.getItem(1).getCount() != count || machine.saveWithoutMetadata().getShort("BurnTime") != 0) {
                throw new AssertionError("Fuel denial changed: " + events.cancellations);
            }
            observations.add("events," + events.experience + "," + events.cancellations + "," + count);
            var nested = events.nested.saveWithoutMetadata();
            if (nested.getShort("CookTime") != 2) throw new AssertionError("Nested smoker: " + nested);
            observations.add("nested," + nested.getShort("CookTime") + "," + nested.getShort("BurnTime"));
            events.nested.clearContent();
            world.removeBlock(pos.east(), false);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(events);
        }
        machine.getItem(0).shrink(1);
        for (int burn : new int[]{2, 1, 0}) {
            var state = machine.saveWithoutMetadata();
            state.putShort("BurnTime", (short) burn);
            state.putShort("CookTime", (short) (state.getShort("CookTimeTotal") - 1));
            machine.load(state);
            machine.setItem(1, ItemStack.EMPTY);
            tick(world, machine);
            observations.add("boundary," + burn + "," + machine.saveWithoutMetadata().getShort("CookTime") + "," + handler.getStackInSlot(0));
        }
        machine.setItem(2, ItemStack.EMPTY);
        machine.setItem(1, new ItemStack(Items.LAVA_BUCKET));
        tick(world, machine);
        observations.add("remainder," + machine.getItem(1));
        machine.getItem(0).getOrCreateTag().putBoolean("test", true);
        tick(world, machine);
        observations.add("tagged," + machine.saveWithoutMetadata().getShort("CookTime"));
        machine.setItem(2, new ItemStack(Items.STONE, 64));
        tick(world, machine);
        observations.add("blocked," + machine.saveWithoutMetadata().getShort("CookTime"));
        machine.clearContent();
        hopper.clearContent();
        world.removeBlock(pos, false);
        world.removeBlock(pos.below(), false);
    }

    private static void tick(ServerLevel world, AbstractFurnaceBlockEntity machine) {
        AbstractFurnaceBlockEntity.serverTick(world, machine.getBlockPos(), machine.getBlockState(), machine);
    }
}
