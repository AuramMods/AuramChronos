package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Patch;
import art.arcane.auramchronos.smoke.scenes.Scene;
import art.arcane.auramchronos.smoke.scenes.Scenes;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Checks every small patch in one start. The scenes run with Chronos off, which shows that they work at all, and then
 * on, with each patched call compared to the original. After that every kind of mob in the pack gets a while to live
 * among others, so the shared searches are compared for whatever those mobs look for.
 */
@Mod.EventBusSubscriber(modid = "auramchronos_smoke")
public final class SceneLab {
    private static final int FLOOR = LoadArena.FLOOR, SPACING = 64, SETTLE = 40, CROWD = 24, LIFE = 120;
    private static final BlockPos ZOO = new BlockPos(8, FLOOR, 1032);
    private static SceneLab active;

    private static final class Stage {
        final Scene scene;
        final BlockPos middle;
        String end;
        boolean failed;
        Stage(Scene scene, BlockPos middle) { this.scene = scene; this.middle = middle; }
    }

    private final MinecraftServer server;
    private final ServerLevel world;
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final List<String> faults = new ArrayList<>();
    private List<Stage> stages = List.of();
    private boolean on, built;
    private int turn, round;
    private final List<EntityType<?>> kinds = new ArrayList<>();
    private final List<String> unmade = new ArrayList<>();
    private int lived;

    private SceneLab(MinecraftServer server) {
        this.server = server;
        world = server.overworld();
        command("chronos off");
        var rules = world.getGameRules();
        rules.getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_RANDOMTICKING).set(0, server);
        raise(0);
        if (Boolean.getBoolean("lab.zoo")) {
            for (var kind : ForgeRegistries.ENTITY_TYPES) kinds.add(kind);
            java.util.Collections.shuffle(kinds, new Random(104729));
        }
        force(ZOO);
    }

    static void begin(MinecraftServer server) { active = new SceneLab(server); }

    private void command(String text) {
        if (server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), text) == 0) throw new AssertionError("Command failed: " + text);
    }

    private void force(BlockPos middle) {
        var home = new ChunkPos(middle);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) world.setChunkForced(home.x + x, home.z + z, true);
    }

    // Both runs get fresh ground.
    private void raise(int row) {
        var next = new ArrayList<Stage>();
        for (var scene : Scenes.installed()) next.add(new Stage(scene, new BlockPos(8 + next.size() * SPACING, FLOOR, 8 + row * SPACING * 2)));
        stages = next;
        stages.forEach(stage -> force(stage.middle));
        turn = -SETTLE;
        built = false;
    }

    private boolean ready(BlockPos middle) {
        var home = new ChunkPos(middle);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            long chunk = ChunkPos.asLong(home.x + x, home.z + z);
            if (!world.shouldTickBlocksAt(chunk) || !world.areEntitiesLoaded(chunk)) return false;
        }
        return true;
    }

    private void fail(Stage stage, Throwable problem) {
        stage.failed = true;
        stage.end = problem.toString();
        faults.add((on ? "on: " : "off: ") + stage.scene.getClass().getSimpleName() + ": " + problem);
    }

    /** Whether every scene has come to its end. */
    private boolean play() {
        if (!built) {
            if (turn++ < 0 || !stages.stream().allMatch(stage -> ready(stage.middle))) return false;
            for (var stage : stages) try { stage.scene.build(world, stage.middle); } catch (Throwable problem) { fail(stage, problem); }
            built = true;
            turn = 0;
            return false;
        }
        for (var stage : stages) if (stage.end == null) try {
            if ((stage.end = stage.scene.watch(world, stage.middle, turn)) == null && turn >= Scene.PATIENCE) throw new AssertionError("Nothing came of it");
        } catch (Throwable problem) { fail(stage, problem); }
        turn++;
        return stages.stream().allMatch(stage -> stage.end != null);
    }

    private void record(String name) {
        var rows = new LinkedHashMap<String, Object>();
        for (var stage : stages) {
            rows.put(stage.scene.getClass().getSimpleName(), (stage.failed ? "FAILED " : "") + stage.end);
            for (var leftover : world.getEntitiesOfClass(Entity.class, new AABB(stage.middle).inflate(SPACING / 2.0 - 2))) leftover.discard();
        }
        report.put(name, rows);
    }

    /** A crowd of kinds that have nothing to do with each other, fenced in together. False when there are none left. */
    private boolean zoo() {
        if (turn == 0) {
            for (var old : world.getEntitiesOfClass(Entity.class, new AABB(ZOO).inflate(40))) old.discard();
            if (round * CROWD >= kinds.size()) return false;
            for (int place = 0; place < CROWD && round * CROWD + place < kinds.size(); place++) {
                var kind = kinds.get(round * CROWD + place);
                try {
                    if (!(kind.create(world) instanceof Mob mob)) continue;
                    mob.moveTo(ZOO.getX() + place % 6 * 5 - 12, FLOOR, ZOO.getZ() + place / 6 * 5 - 8, 0, 0);
                    mob.setPersistenceRequired();
                    if (world.addFreshEntity(mob)) lived++;
                } catch (Throwable problem) { unmade.add(EntityType.getKey(kind) + ": " + problem); }
            }
            round++;
        }
        turn = (turn + 1) % LIFE;
        return true;
    }

    private void finish() throws IOException {
        report.put("zoo", Map.of("kinds", kinds.size(), "lived", lived, "unmade", unmade));
        report.put("patches", Patch.report());
        report.put("faults", faults);
        Files.writeString(Path.of("scenes.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        Files.writeString(Path.of("chronos-pass.txt"), "Scenes: " + stages.size() + ", kinds of mob: " + lived + "\n");
        active = null;
        server.halt(false);
    }

    private void advance() throws IOException {
        world.resetEmptyTime();
        if (!report.containsKey("on")) {
            if (!play()) return;
            record(on ? "on" : "off");
            if (on) {
                turn = 0;
                return;
            }
            on = true;
            command("chronos on");
            Patch.clear();
            raise(1);
        } else if (!ready(ZOO) || zoo()) return;
        else finish();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST) public static void tick(TickEvent.ServerTickEvent event) throws IOException {
        if (active == null || event.phase != TickEvent.Phase.END || event.getServer() != active.server) return;
        try {
            active.advance();
        } catch (Throwable problem) {
            LoadLab.leave(1);
            throw problem;
        }
    }
}
