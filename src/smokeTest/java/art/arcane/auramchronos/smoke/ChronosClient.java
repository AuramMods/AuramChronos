package art.arcane.auramchronos.smoke;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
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
                client.createWorldOpenFlows().loadLevel(title, System.getProperty("auram.smoke.secondWorld", SAVE));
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
        var settings = new LevelSettings("Auram Startup QA", GameType.CREATIVE, false,
                Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        client.createWorldOpenFlows().createFreshLevel(SAVE, settings,
                new WorldOptions(Long.getLong("auram.smoke.seed", 104729L), false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions());
    }
}
