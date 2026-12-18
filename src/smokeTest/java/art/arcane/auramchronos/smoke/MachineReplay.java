package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.smoke.mixin.ChronosTickerAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.brewing.PotionBrewEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.List;

public final class MachineReplay {
    private final List<String> events;
    private final ServerLevel world;
    private final HopperBlockEntity hopper;

    private MachineReplay(List<String> events, ServerLevel world, HopperBlockEntity hopper) {
        this.events = events;
        this.world = world;
        this.hopper = hopper;
    }

    @SubscribeEvent
    public void cancel(PotionBrewEvent.Pre event) {
        events.add("pre:" + event.getItem(3));
        event.setItem(0, ItemStack.EMPTY);
        event.setCanceled(true);
        if (HopperBlockEntity.suckInItems(world, hopper)) throw new AssertionError("Repeated transfer in callback");
    }

    @SubscribeEvent
    public void brewed(PotionBrewEvent.Post event) {
        events.add("post:" + event.getItem(0));
    }

    static void run(ServerLevel world, BlockPos pos, List<String> events) {
        var inlet = pos.east();
        world.setBlockAndUpdate(inlet, Blocks.HOPPER.defaultBlockState());
        var hopper = (HopperBlockEntity) world.getBlockEntity(inlet);
        var drop = new ItemEntity(world, inlet.getX() + 2.5, inlet.getY() + 1.1, inlet.getZ() + .5,
                new ItemStack(Items.CARROT, 2), 0, 0, 0);
        if (!world.addFreshEntity(drop) || HopperBlockEntity.suckInItems(world, hopper)) throw new AssertionError("Early pickup");
        drop.setPos(drop.getX() - 2, drop.getY(), drop.getZ());
        if (!HopperBlockEntity.suckInItems(world, hopper) || !drop.isRemoved() || HopperBlockEntity.suckInItems(world, hopper)
                || hopper.getItem(0).getCount() != 2) throw new AssertionError("Missing or repeated pickup");
        events.add("pickup:" + hopper.saveWithoutMetadata());
        world.setBlockAndUpdate(pos, Blocks.BREWING_STAND.defaultBlockState());
        var stand = (BrewingStandBlockEntity) world.getBlockEntity(pos);
        var player = FakePlayerFactory.getMinecraft(world);
        var menu = (BrewingStandMenu) stand.createMenu(1, player.getInventory(), player);
        var handler = stand.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.EAST).orElseThrow(AssertionError::new);
        check(stand, menu, events, false);
        if (ChronosWorkshop.IDLE) {
            stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
            check(stand, menu, events, false);
            if (menu.getFuel() != 20) throw new AssertionError("Missed refuel");
            check(stand, menu, events, false);
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            var potion = PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.WATER);
            if (!handler.insertItem(0, potion, false).isEmpty()) throw new AssertionError("Missed bottle insert");
            check(stand, menu, events, true);
            if (ChronosWorkshop.IDLE) check(stand, menu, events, true);
            if (attempt == 2) break;
            if (attempt == 0) stand.getItem(0).shrink(1);
            else if (handler.extractItem(0, 1, false).isEmpty()) throw new AssertionError("Missed bottle extract");
            check(stand, menu, events, false);
        }
        stand.setItem(3, new ItemStack(Items.NETHER_WART));
        stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
        check(stand, menu, events, true);
        var listener = new MachineReplay(events, world, hopper);
        MinecraftForge.EVENT_BUS.register(listener);
        try {
            for (int remaining = 399; remaining >= 0; remaining--) {
                check(stand, menu, events, remaining > 0);
                if (menu.getBrewingTicks() != remaining) throw new AssertionError("Wrong brew time " + remaining);
            }
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
        }
        if (events.stream().filter(event -> event.startsWith("pre:")).count() != 1 || stand.getItem(3).isEmpty())
            throw new AssertionError("Brew cancellation lost");
        var saved = stand.saveWithoutMetadata();
        stand.clearContent();
        world.removeBlock(pos, false);
        world.setBlockAndUpdate(pos, Blocks.BREWING_STAND.defaultBlockState());
        var replacement = (BrewingStandBlockEntity) world.getBlockEntity(pos);
        if (replacement == stand || !stand.isRemoved()) throw new AssertionError("Stale stand");
        replacement.load(saved);
        check(replacement, (BrewingStandMenu) replacement.createMenu(2, player.getInventory(), player), events, false);
        replacement.clearContent();
        hopper.clearContent();
        world.removeBlock(pos, false);
        world.removeBlock(inlet, false);
    }

    private static void check(BrewingStandBlockEntity stand, BrewingStandMenu menu, List<String> events, boolean present) {
        var ticker = stand.getBlockState().getTicker(stand.getLevel(), BlockEntityType.BREWING_STAND);
        ticker.tick(stand.getLevel(), stand.getBlockPos(), stand.getBlockState(), stand);
        if (stand.getBlockState().getValue(BrewingStandBlock.HAS_BOTTLE[0]) != present || menu.getSlot(0).hasItem() != present)
            throw new AssertionError("Stale bottle flag or menu");
        events.add(menu.getBrewingTicks() + ":" + menu.getFuel() + ":" + AbstractContainerMenu.getRedstoneSignalFromContainer(stand)
                + ":" + stand.getBlockState() + ":" + stand.saveWithoutMetadata());
    }

    static void campfires(ServerLevel world, BlockPos pos, List<String> events) {
        for (var block : List.of(Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE)) {
            var lit = block.defaultBlockState();
            CampfireWindow.place(world, pos, lit);
            var fire = (CampfireBlockEntity) world.getBlockEntity(pos);
            var slots = fire.getItems();
            if (CampfireWindow.observing() && block == Blocks.CAMPFIRE) CampfireWindow.exercise(fire);
            check(fire, 0, events);
            if (!fire.placeFood(null, new ItemStack(Items.BEEF), 200)) throw new AssertionError("Missing food");
            check(fire, 1, events);
            var food = slots.set(0, ItemStack.EMPTY);
            check(fire, 1, events);
            slots.set(0, food);
            check(fire, 2, events);
            check(fire, 3, events);
            slots.set(0, ItemStack.EMPTY);
            var saved = fire.saveWithoutMetadata();
            world.removeBlock(pos, false);
            world.setBlockAndUpdate(pos, lit.setValue(CampfireBlock.LIT, false));
            var replacement = (CampfireBlockEntity) world.getBlockEntity(pos);
            if (fire == replacement || !fire.isRemoved()) throw new AssertionError("Stale campfire");
            replacement.load(saved);
            check(replacement, 1, events);
            check(replacement, 0, events);
            check(replacement, 0, events);
            world.removeBlock(pos, false);
        }
    }

    static void dispatch(ServerLevel world, BlockPos pos, List<String> events) {
        var tickers = ((ChronosTickerAccess) world.getChunkAt(pos)).chronosSmoke$tickers();
        var lit = Blocks.CAMPFIRE.defaultBlockState();
        world.setBlockAndUpdate(pos, lit);
        var fire = (CampfireBlockEntity) world.getBlockEntity(pos);
        var ticker = tickers.get(pos);
        var items = fire.getItems();
        var empty = fire.saveWithoutMetadata().copy();
        ticker.tick();
        ticker.tick();
        if (!fire.placeFood(null, new ItemStack(Items.BEEF), 200)) throw new AssertionError("Missing input");
        ticker.tick();
        progress(fire, 1, events);
        var active = fire.saveWithoutMetadata().copy();
        items.clear();
        ticker.tick();
        ticker.tick();
        var view = items.subList(0, 1).listIterator();
        view.next();
        view.set(new ItemStack(Items.BEEF));
        ticker.tick();
        progress(fire, 2, events);
        fire.load(empty);
        ticker.tick();
        ticker.tick();
        fire.load(active);
        ticker.tick();
        progress(fire, 2, events);
        items.clear();
        ticker.tick();
        ticker.tick();
        world.setBlockAndUpdate(pos, lit.setValue(CampfireBlock.LIT, false));
        if (ticker != tickers.get(pos)) throw new AssertionError("Expected a rebound wrapper");
        ticker.tick();
        progress(fire, 0, events);
        world.removeBlock(pos, false);
        if (!ticker.isRemoved()) throw new AssertionError("Ticker retained past removal");
        world.setBlockAndUpdate(pos, lit);
        var replacement = (CampfireBlockEntity) world.getBlockEntity(pos);
        if (ticker == tickers.get(pos) || replacement == fire) throw new AssertionError("Stale binding");
        replacement.load(active);
        ticker.tick();
        tickers.get(pos).tick();
        progress(replacement, 2, events);
        world.removeBlock(pos, false);
    }

    private static void check(CampfireBlockEntity fire, int progress, List<String> events) {
        var state = fire.getBlockState();
        state.getTicker(fire.getLevel(), BlockEntityType.CAMPFIRE).tick(fire.getLevel(), fire.getBlockPos(), state, fire);
        progress(fire, progress, events);
    }

    private static void progress(CampfireBlockEntity fire, int progress, List<String> events) {
        var data = fire.saveWithoutMetadata();
        if (data.getIntArray("CookingTimes")[0] != progress) throw new AssertionError("Wrong progress " + data);
        events.add("campfire:" + fire.getBlockState() + ":" + data);
    }
}
