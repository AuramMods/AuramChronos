package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;

import static art.arcane.auramchronos.Chronos.*;
import static net.minecraft.commands.Commands.*;

@Mod.EventBusSubscriber(modid = AuramChronos.MOD_ID)
public final class ChronosCommands {
    private static final AtomicBoolean WRITING = new AtomicBoolean();
    private static volatile String exportStatus = "No exports";

    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(controls());
        var root = literal("chronosdebug").requires(source -> source.hasPermission(2))
                .executes(context -> status(context.getSource()))
                .then(literal("status").executes(context -> status(context.getSource())))
                .then(literal("reset").executes(context -> change(context.getSource(), null, null, null, null)))
                .then(literal("jobs").then(argument("count", IntegerArgumentType.integer(1, 4096)).executes(context ->
                        change(context.getSource(), null, null, limits -> limits.withJobs(IntegerArgumentType.getInteger(context, "count")), null))))
                .then(literal("capture").then(argument("limit", IntegerArgumentType.integer(0, 65536)).executes(context ->
                        change(context.getSource(), null, null, null, IntegerArgumentType.getInteger(context, "limit")))))
                .then(literal("inspect").then(argument("x", IntegerArgumentType.integer()).then(argument("z", IntegerArgumentType.integer())
                        .executes(context -> inspect(context.getSource(), IntegerArgumentType.getInteger(context, "x"),
                                IntegerArgumentType.getInteger(context, "z"))))))
                .then(literal("export").executes(context -> export(context.getSource())));
        if (MachineEngine.INSTALLED) {
            root.then(literal("family").executes(context -> families(context.getSource()))
                    .then(argument("name", StringArgumentType.word()).suggests((context, builder) ->
                            net.minecraft.commands.SharedSuggestionProvider.suggest(MachineEngine.families(context.getSource().getServer()).keySet(), builder))
                            .then(argument("enabled", BoolArgumentType.bool()).executes(context -> {
                                var source = context.getSource();
                                if (!MachineEngine.family(source.getServer(), StringArgumentType.getString(context, "name"),
                                        BoolArgumentType.getBool(context, "enabled"))) {
                                    source.sendFailure(Component.literal("Unknown family. Run /chronosdebug family for exact names."));
                                    return 0;
                                }
                                return families(source);
                            }))));
            event.getDispatcher().register(root);
            return;
        }
        root.then(literal("workers").then(argument("count", IntegerArgumentType.integer(0, ChronosPreferences.MAX_WORKERS))
                .executes(context -> change(context.getSource(), null, null,
                        limits -> limits.withWorkers(IntegerArgumentType.getInteger(context, "count")), null))));
        root.then(literal("ground-burst").then(argument("enabled", BoolArgumentType.bool()).executes(context -> {
            burst(context.getSource().getServer(), BoolArgumentType.getBool(context, "enabled"));
            return status(context.getSource());
        })));
        root.then(literal("ground-memo").then(argument("enabled", BoolArgumentType.bool()).executes(context -> {
            memo(context.getSource().getServer(), BoolArgumentType.getBool(context, "enabled"));
            return status(context.getSource());
        })));
        for (Mode mode : Mode.values()) {
            var command = literal(mode.name().toLowerCase(Locale.ROOT)).executes(context -> change(context.getSource(), null, mode, null, null));
            for (Site site : Site.values()) {
                if (site == Site.ROUTES && mode != Mode.OFF && mode != Mode.SHADOW) continue;
                var selection = literal(site.name().toLowerCase(Locale.ROOT))
                        .executes(context -> change(context.getSource(), site, mode, null, null));
                command.then(selection);
            }
            root.then(command);
        }
        event.getDispatcher().register(root);
    }

    static LiteralArgumentBuilder<CommandSourceStack> controls() {
        return literal("chronos").requires(source -> source.hasPermission(2)
                        || source.getEntity() instanceof ServerPlayer player
                        && !source.getServer().isDedicatedServer()
                        && source.getServer().isSingleplayerOwner(player.getGameProfile()))
                .executes(context -> summary(context.getSource(), false))
                .then(literal("on").executes(context -> toggle(context.getSource(), true)))
                .then(literal("off").executes(context -> toggle(context.getSource(), false)))
                .then(literal("workers").executes(context -> summary(context.getSource(), true))
                        .then(argument("count", IntegerArgumentType.integer(0, ChronosPreferences.MAX_WORKERS))
                                .executes(context -> workers(context.getSource(), IntegerArgumentType.getInteger(context, "count")))));
    }

    private static int toggle(CommandSourceStack source, boolean enabled) {
        if (!MachineEngine.INSTALLED) return locked(source);
        MachineEngine.enable(source.getLevel(), enabled);
        if ((owner(source.getServer()) != null) != enabled) {
            source.sendFailure(Component.literal("Chronos could not switch in this world."));
            return 0;
        }
        ChronosPreferences.of(source.getServer()).enabled(enabled);
        return summary(source, false);
    }

    private static int workers(CommandSourceStack source, int count) {
        if (!MachineEngine.INSTALLED) return locked(source);
        MachineEngine.workers(source.getServer(), count);
        ChronosPreferences.of(source.getServer()).workers(count);
        return summary(source, false);
    }

    private static int locked(CommandSourceStack source) {
        source.sendFailure(Component.literal("Chronos is disabled at startup. Remove -Dauramchronos.engine=false and restart."));
        return 0;
    }

    private static int summary(CommandSourceStack source, boolean help) {
        if (!MachineEngine.INSTALLED) return locked(source);
        boolean enabled = owner(source.getServer()) != null;
        int count = MachineEngine.workers(source.getServer());
        var message = Component.literal("Chronos ").append(Component.literal(enabled ? "ON" : "OFF")
                .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED));
        String workers = count == 0 ? "Inline" : count + (count == 1 ? " worker" : " workers");
        message.append(Component.literal("  •  " + workers + (enabled ? "" : " when enabled") + "  ").withStyle(ChatFormatting.GRAY));
        String action = enabled ? "/chronos off" : "/chronos on";
        message.append(Component.literal("[" + action + "]").withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, action))));
        if (help) message.append("\n/chronos workers <0–32>  •  0 runs on the server thread.");
        source.sendSuccess(() -> message, false);
        return 1;
    }

    private static int change(CommandSourceStack source, Site site, Mode mode, UnaryOperator<PredictionLane.Limits> adjust, Integer capture) {
        if (mode == null && owner(source.getServer()) == null) return status(source);
        configure(source.getServer(), site, mode, adjust, capture);
        return status(source);
    }

    private static int families(CommandSourceStack source) {
        return reply(source, "Family settings: " + MachineEngine.families(source.getServer()));
    }

    private static int status(CommandSourceStack source) {
        var runtime = owner(source.getServer());
        if (MachineEngine.INSTALLED && runtime == null) return reply(source, "Chronos is off. Use /chronos on.\n" + exportStatus);
        return reply(source, (runtime == null ? "No active diagnostic session." : runtime.status())
                + (MachineEngine.INSTALLED ? "\nEvents: " + MachineEngine.status(source.getLevel()) : "") + "\n" + exportStatus);
    }

    private static int inspect(CommandSourceStack source, int chunkX, int chunkZ) {
        var runtime = owner(source.getServer());
        return runtime == null ? status(source) : reply(source, runtime.inspect(source.getLevel().dimension().location().toString(), chunkX, chunkZ));
    }

    private static int reply(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int export(CommandSourceStack source) {
        var runtime = owner(source.getServer());
        if (runtime == null) return status(source);
        if (!WRITING.compareAndSet(false, true)) return reply(source, exportStatus);
        Path file = Path.of("chronos", UUID.randomUUID() + ".json");
        Map<String, Object> frozen = runtime.snapshot();
        exportStatus = "Writing " + file;
        Thread writer = new Thread(null, () -> {
            try {
                Files.createDirectories(file.getParent());
                var partial = file.resolveSibling(file.getFileName() + ".part");
                Chronos.write(partial, frozen);
                Files.move(partial, file);
                exportStatus = "Saved " + file;
            } catch (IOException | RuntimeException failure) {
                exportStatus = "Export failed: " + failure.getMessage();
            } finally { WRITING.set(false); }
        }, "Chronos export", 0, false);
        writer.setDaemon(true);
        writer.start();
        return reply(source, exportStatus);
    }
}
