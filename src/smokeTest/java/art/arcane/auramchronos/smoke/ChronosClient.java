package art.arcane.auramchronos.smoke;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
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
    private static int requested;

    private static void observeMenu(Minecraft client) {
        int request = EngineLifecycle.menuRequest;
        var player = client.player;
        var oven = EngineLifecycle.OVEN;
        if (request == EngineLifecycle.menuObserved || player == null || client.level == null || client.gameMode == null) return;
        if (player.containerMenu instanceof AbstractFurnaceMenu menu) {
            if (!menu.getSlot(0).getItem().is(Items.IRON_ORE) || !menu.isLit() || menu.getBurnProgress() == 0) return;
            System.out.println("Chronos client furnace " + request + " progress=" + menu.getBurnProgress());
            player.closeContainer();
            EngineLifecycle.menuObserved = request;
        } else if (requested != request && client.level.getBlockState(oven).is(Blocks.FURNACE)
                && oven.closerToCenterThan(player.position(), 4)) {
            requested = request;
            var hit = new BlockHitResult(oven.getCenter(), Direction.SOUTH, oven, false);
            client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        }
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
