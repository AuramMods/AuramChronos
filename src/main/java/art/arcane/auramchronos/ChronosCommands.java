package art.arcane.auramchronos;

import art.arcane.auramchronos.api.PredictionLane;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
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
        var root = literal("chronos").requires(source -> source.hasPermission(2))
                .executes(context -> status(context.getSource()))
                .then(literal("status").executes(context -> status(context.getSource())))
                .then(literal("engine").then(argument("enabled", BoolArgumentType.bool()).executes(context -> {
                    if (!MachineEngine.INSTALLED) return reply(context.getSource(), "Start with -Dauramchronos.engine=true");
                    boolean enabled = BoolArgumentType.getBool(context, "enabled");
                    MachineEngine.enable(context.getSource().getLevel(), enabled);
                    return status(context.getSource());
                })))
                .then(literal("reset").executes(context -> change(context.getSource(), null, null, null, null)))
                .then(literal("workers").then(argument("count", IntegerArgumentType.integer(0, 32)).executes(context ->
                        change(context.getSource(), null, null, limits -> limits.withWorkers(IntegerArgumentType.getInteger(context, "count")), null))))
                .then(literal("jobs").then(argument("count", IntegerArgumentType.integer(1, 4096)).executes(context ->
                        change(context.getSource(), null, null, limits -> limits.withJobs(IntegerArgumentType.getInteger(context, "count")), null))))
                .then(literal("capture").then(argument("limit", IntegerArgumentType.integer(0, 65536)).executes(context ->
                        change(context.getSource(), null, null, null, IntegerArgumentType.getInteger(context, "limit")))))
                .then(literal("inspect").then(argument("x", IntegerArgumentType.integer()).then(argument("z", IntegerArgumentType.integer())
                        .executes(context -> inspect(context.getSource(), IntegerArgumentType.getInteger(context, "x"),
                                IntegerArgumentType.getInteger(context, "z"))))))
                .then(literal("export").executes(context -> export(context.getSource())));
        if (MachineEngine.INSTALLED) {
            root.then(literal("off").executes(context -> {
                MachineEngine.enable(context.getSource().getLevel(), false);
                return status(context.getSource());
            }));
            root.then(literal("family").executes(context -> families(context.getSource()))
                    .then(argument("name", StringArgumentType.word()).suggests((context, builder) ->
                            net.minecraft.commands.SharedSuggestionProvider.suggest(MachineEngine.families(context.getSource().getServer()).keySet(), builder))
                            .then(argument("enabled", BoolArgumentType.bool()).executes(context -> {
                                var source = context.getSource();
                                if (!MachineEngine.family(source.getServer(), StringArgumentType.getString(context, "name"),
                                        BoolArgumentType.getBool(context, "enabled"))) {
                                    source.sendFailure(Component.literal("Unknown family. Run /chronos family for exact names."));
                                    return 0;
                                }
                                return families(source);
                            }))));
            event.getDispatcher().register(root);
            return;
        }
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
                if (site == Site.SLEEP && (mode == Mode.APPLY || mode == Mode.OFF)) {
                    for (Site family : SLEEPERS) {
                        selection.then(literal(family.name().toLowerCase(Locale.ROOT)).executes(context -> {
                            configure(context.getSource().getServer(), site, mode, null, null, family);
                            return status(context.getSource());
                        }));
                    }
                }
                command.then(selection);
            }
            root.then(command);
        }
        event.getDispatcher().register(root);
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
        if (MachineEngine.INSTALLED && runtime == null) return reply(source, "Engine off. /chronos engine true to resume.\n" + exportStatus);
        return reply(source, (runtime == null ? "Site experiments off. /chronos observe | shadow | apply [site]" : runtime.status())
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
