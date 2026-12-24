package art.arcane.auramchronos.smoke;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;

@Mod.EventBusSubscriber(modid = "auramchronos_smoke", value = Dist.CLIENT)
public final class ChronosClient {
    private static final String SAVE = "auram-world-startup-smoke";
    private static final long WARMUP = Integer.getInteger("auram.smoke.titleWarmupSeconds", 0) * 1_000_000_000L;
    private static long firstTitleFrame;
    private static boolean opened, reopened;
    private static boolean eastbound = true;
    private static EngineLifecycle.Request requested, acted;
    private static int expectedSticks;

    private static void observeMenu(Minecraft client) {
        var request = EngineLifecycle.menuRequest;
        var player = client.player;
        if (request == null || request == EngineLifecycle.menuObserved || player == null || client.level == null || client.gameMode == null) return;
        var pos = request.pos();
        if (requested != request) {
            var block = pos.equals(EngineLifecycle.OVEN) ? Blocks.FURNACE : pos.equals(EngineLifecycle.DESK) ? Blocks.LECTERN
                    : pos.equals(EngineLifecycle.CENTRIFUGE) ? net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                    new net.minecraft.resources.ResourceLocation("thermal", "machine_centrifuge")) : Blocks.CRAFTING_TABLE;
            if (!client.level.getBlockState(pos).is(block) || !client.level.getBlockState(EngineLifecycle.STAND.below()).is(Blocks.STONE)) return;
            if (pos.equals(EngineLifecycle.OVEN)) EngineLifecycle.platformReady = request;
            if (!pos.closerToCenterThan(player.position(), 4)) return;
            requested = request;
            var hit = new BlockHitResult(pos.getCenter(), Direction.SOUTH, pos, false);
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
            return;
        }
        if (pos.equals(EngineLifecycle.OVEN) && player.containerMenu instanceof AbstractFurnaceMenu menu) {
            if (!menu.getSlot(0).getItem().is(Items.IRON_ORE) || !menu.isLit() || menu.getBurnProgress() == 0) return;
            System.out.println("Chronos client furnace " + request + " progress=" + menu.getBurnProgress());
        } else if (pos.equals(EngineLifecycle.DESK) && player.containerMenu instanceof LecternMenu menu) {
            if (!menu.getBook().is(Items.WRITTEN_BOOK)) return;
            if (acted != request) {
                if (menu.getPage() != 0) throw new AssertionError("initial page");
                acted = request;
                client.gameMode.handleInventoryButtonClick(menu.containerId, LecternMenu.BUTTON_NEXT_PAGE);
                return;
            }
            if (menu.getPage() != 1) return;
            System.out.println("Chronos client lectern " + request + " page=" + menu.getPage());
        } else if (pos.equals(EngineLifecycle.TABLE) && player.containerMenu instanceof CraftingMenu menu) {
            EngineLifecycle.clientGrid = "result=" + menu.getSlot(0).getItem() + ", inputs=" + menu.getSlot(1).getItem()
                    + "/" + menu.getSlot(4).getItem() + ", hotbar=" + player.getInventory().getItem(7) + "/" + player.getInventory().getItem(8)
                    + ", sticks=" + player.getInventory().countItem(Items.STICK) + ", acted=" + (acted == request);
            if (acted != request) {
                if (EngineLifecycle.recipeReady != request) {
                    int slot = menu.getSlot(1).hasItem() ? 4 : 1;
                    int hotbar = slot == 1 ? 7 : 8;
                    if (!menu.getSlot(slot).hasItem() && player.getInventory().getItem(hotbar).is(Items.OAK_PLANKS))
                        client.gameMode.handleInventoryMouseClick(menu.containerId, slot, hotbar, ClickType.SWAP, player);
                    return;
                }
                if (!menu.getSlot(0).getItem().is(Items.STICK)
                        || !menu.getSlot(1).hasItem() || !menu.getSlot(4).hasItem()) return;
                expectedSticks = player.getInventory().countItem(Items.STICK) + menu.getSlot(0).getItem().getCount();
                client.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, player);
                if (!menu.getSlot(1).hasItem() && !menu.getSlot(4).hasItem()) acted = request;
                return;
            }
            if (menu.getSlot(0).hasItem() || menu.getSlot(1).hasItem() || menu.getSlot(4).hasItem()) return;
            if (player.getInventory().countItem(Items.STICK) != expectedSticks) return;
            System.out.println("Chronos client crafting " + request + " sticks=" + player.getInventory().countItem(Items.STICK));
        } else if (pos.equals(EngineLifecycle.CENTRIFUGE) && player.containerMenu != player.inventoryMenu) {
            var menu = player.containerMenu;
            if (menu.slots.stream().noneMatch(slot -> slot.container != player.getInventory() && slot.getItem().is(Items.ALLIUM))) return;
            System.out.println("Chronos client centrifuge " + request + " synchronized " + menu.getClass().getName());
        } else return;
        player.closeContainer();
        EngineLifecycle.menuObserved = request;
    }

    @SubscribeEvent
    public static void fly(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!DistanceDemand.FLIGHT || !"chronos".equals(System.getProperty("auram.smoke")) || reopened) return;
        var player = event.getEntity();
        if (!Minecraft.getInstance().hasSingleplayerServer() || !player.getAbilities().flying || player.getY() < 145) return;
        if (player.getX() > 424) eastbound = false;
        if (player.getX() < 328) eastbound = true;
        player.setYRot(eastbound ? -90 : 90);
        player.setSprinting(true);
        var input = event.getInput();
        input.up = true;
        input.forwardImpulse = 1;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !"chronos".equals(System.getProperty("auram.smoke"))) return;
        Minecraft client = Minecraft.getInstance();
        if (Boolean.getBoolean("lab.engineSwitch")) observeMenu(client);
        if (Boolean.getBoolean("lab.interact") || BoxMenuReplay.ENABLED) ChronosInteraction.tick(client);
        if (ClientWatch.ENABLED) {
            try {
                ClientWatch.tick(client);
            } catch (java.io.IOException problem) {
                throw new java.io.UncheckedIOException(problem);
            }
        }
        if (Files.exists(Path.of("chronos-pass.txt"))) {
            client.stop();
            return;
        }
        if (opened) {
            if (!reopened && client.level != null && Files.exists(Path.of("chronos-reopen.txt"))) {
                reopened = true;
                var title = new TitleScreen();
                client.level.disconnect();
                client.clearLevel(title);
                if (Boolean.getBoolean("lab.engineSwitch")) create(client, SAVE + "-second");
                else client.createWorldOpenFlows().loadLevel(title, System.getProperty("auram.smoke.secondWorld", SAVE));
            }
            return;
        }
        if (client.getOverlay() != null || client.screen == null) return;
        long now = System.nanoTime();
        if (firstTitleFrame == 0) firstTitleFrame = now;
        if (now - firstTitleFrame < WARMUP) return;
        opened = true;
        if (Boolean.getBoolean("auram.smoke.worldTemplate")) {
            client.createWorldOpenFlows().loadLevel(client.screen, SAVE);
            return;
        }
        create(client, SAVE);
    }

    private static void create(Minecraft client, String name) {
        var settings = new LevelSettings("Auram Startup QA", GameType.CREATIVE, false,
                Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        client.createWorldOpenFlows().createFreshLevel(name, settings,
                new WorldOptions(Long.getLong("auram.smoke.seed", 104729L), false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions());
    }
}
