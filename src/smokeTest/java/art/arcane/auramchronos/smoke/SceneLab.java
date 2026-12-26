package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Patch;
import art.arcane.auramchronos.smoke.scenes.Scene;
import art.arcane.auramchronos.smoke.scenes.Scenes;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.state.BlockState;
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
import java.util.Arrays;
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
    private static final int FLOOR = LoadArena.FLOOR, SPACING = 64, SETTLE = 40, CROWD = 30, LIFE = 80, STAY = 12;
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
    private BlockPos zoo, yard;
    /** One player over each scene. The first one also goes along to the zoo. */
    private final List<LoadHand> watchers = new ArrayList<>();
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
        while (watchers.size() < stages.size()) watchers.add(new LoadHand(server, stages.get(watchers.size()).middle.above(10)));
        turn = -1;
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

    /** Whether every player is at its scene. The pack takes new players away again to where they begin. */
    private boolean attend() {
        boolean all = true;
        for (int place = 0; place < stages.size(); place++) if (!watchers.get(place).stands(world, stages.get(place).middle)) {
            System.out.println("Chronos scenes: watcher" + place + " was at " + watchers.get(place).player().position() + " in " + watchers.get(place).player().level().dimension().location());
            watchers.get(place).visit(world, stages.get(place).middle);
            all = false;
        }
        return all;
    }

    /** Whether every scene has come to its end. */
    private boolean play() {
        if (!built) {
            boolean joined = true;
            for (int place = 0; place < watchers.size(); place++) joined &= watchers.get(place).join(server, "watcher" + place);
            if (!joined || turn++ < 0) return false;
            if (!attend() || turn < SETTLE || !stages.stream().allMatch(stage -> ready(stage.middle))) return false;
            for (var stage : stages) try { stage.scene.build(world, stage.middle); } catch (Throwable problem) { fail(stage, problem); }
            built = true;
            turn = 0;
            return false;
        }
        if (!attend()) return false;
        for (var stage : stages) if (stage.end == null) try {
            if ((stage.end = stage.scene.watch(world, stage.middle, turn)) == null && turn >= Scene.PATIENCE) throw new AssertionError("Nothing came of it");
        } catch (Throwable problem) { fail(stage, problem); }
        turn++;
        return stages.stream().allMatch(stage -> stage.end != null);
    }

    private void record(String name) {
        var rows = new LinkedHashMap<String, Object>();
        System.out.println("Chronos scenes: " + name + " done");
        for (var stage : stages) {
            rows.put(stage.scene.getClass().getSimpleName(), (stage.failed ? "FAILED " : "") + stage.end);
            clear(stage.middle, SPACING / 2 - 2);
        }
        report.put(name, rows);
    }

    private void clear(BlockPos middle, int reach) {
        for (var leftover : world.getEntitiesOfClass(Entity.class, new AABB(middle).inflate(reach))) if (!(leftover instanceof net.minecraft.world.entity.player.Player)) leftover.discard();
    }

    private static final int ROW = 12, GAP = 3, TRIAL = 160;
    private List<BlockState> machines;

    /** Every kind of machine for a while, powered and fed with ordinary things. False when there are none left. */
    private boolean workshop() {
        if (machines == null) {
            machines = Boolean.getBoolean("lab.machines") ? Census.tickers(world, new BlockPos(8, FLOOR, 2056)) : List.of();
            turn = round = 0;
        }
        int first = round * ROW * ROW;
        if (turn == 0) {
            if (first >= machines.size()) return false;
            if (yard == null || yard.getX() != round / 2 * 128 + 8) {
                force(yard = new BlockPos(round / 2 * 128 + 8, FLOOR, 2056));
                watchers.get(0).visit(world, yard);
            }
            if (!ready(yard)) return true;
            System.out.println("Chronos workshop: " + first + " of " + machines.size());
        }
        for (int place = 0; place < ROW * ROW && first + place < machines.size(); place++) {
            var pos = yard.offset((place % ROW - ROW / 2) * GAP, 0, (place / ROW - ROW / 2) * GAP);
            try {
                if (turn == 0) Census.place(world, pos, machines.get(first + place));
                else if (turn == TRIAL - 1) Census.clear(world, pos);
                else if (turn % 20 == 10) Census.feed(world, pos, round + turn / 20);
            } catch (Throwable problem) {
                if (turn == 0) unmade.add(machines.get(first + place).getBlock() + ": " + problem);
            }
        }
        // The first turns set things up and compile code.
        Census.counting = turn > 40 && turn < TRIAL - 1;
        turn = (turn + 1) % TRIAL;
        if (turn == 0) {
            round++;
            clear(yard, 40);
        }
        return true;
    }

    /** A crowd of kinds that have nothing to do with each other, fenced in together. False when there are none left. */
    private boolean zoo() {
        if (turn == 0) {
            if (zoo != null) clear(zoo, 40);
            if (round * CROWD >= kinds.size()) return false;
            // LimitedChunks lets go of ground no player has visited for a while, so the zoo moves on before that.
            if (round % STAY == 0 && (zoo == null || zoo.getX() != round / STAY * 128 + 8)) {
                force(zoo = new BlockPos(round / STAY * 128 + 8, FLOOR, 1032));
                watchers.get(0).visit(world, zoo);
            }
            if (!ready(zoo)) return true;
            if (round % 10 == 0) System.out.println("Chronos zoo: " + round * CROWD + " of " + kinds.size());
            for (int place = 0; place < CROWD && round * CROWD + place < kinds.size(); place++) {
                var kind = kinds.get(round * CROWD + place);
                try {
                    if (!(kind.create(world) instanceof Mob mob)) continue;
                    mob.moveTo(zoo.getX() + place % 6 * 5 - 12, FLOOR, zoo.getZ() + place / 6 * 5 - 10, 0, 0);
                    mob.setPersistenceRequired();
                    if (world.addFreshEntity(mob)) lived++;
                } catch (Throwable problem) { unmade.add(EntityType.getKey(kind) + ": " + problem); }
            }
            round++;
        }
        Census.counting = turn > 20;
        turn = (turn + 1) % LIFE;
        return true;
    }

    private static final int HERD = 36, SPELL = 160;
    private static final List<String> FOCUS = Arrays.stream(System.getProperty("lab.focus", "").split(",")).filter(name -> !name.isBlank()).toList();
    private final Map<String, Object> focus = new LinkedHashMap<>();
    private BlockPos stall;
    private long opened;

    /** A herd of one kind after another, block or mob, for a profiler to look at. False when there are none left. */
    private boolean study() {
        if (stall == null) turn = round = 0;
        if (round >= FOCUS.size()) return false;
        var name = new ResourceLocation(FOCUS.get(round));
        boolean machine = ForgeRegistries.BLOCKS.containsKey(name);
        if (turn == 0) {
            if (stall == null || stall.getX() != round / 8 * 128 + 8) {
                force(stall = new BlockPos(round / 8 * 128 + 8, FLOOR, 3080));
                watchers.get(0).visit(world, stall);
            }
            if (!ready(stall)) return true;
        }
        for (int place = 0; place < HERD; place++) {
            var pos = stall.offset((place % 6 - 3) * 4, 0, (place / 6 - 3) * 4);
            try {
                if (machine) {
                    if (turn == 0) Census.place(world, pos, ForgeRegistries.BLOCKS.getValue(name).defaultBlockState());
                    else if (turn == SPELL - 1) Census.clear(world, pos);
                    else if (turn % 20 == 10) Census.feed(world, pos, turn / 20);
                } else if (turn == 0 && ForgeRegistries.ENTITY_TYPES.getValue(name).create(world) instanceof Mob mob) {
                    mob.moveTo(pos.getX() + .5, FLOOR, pos.getZ() + .5, 0, 0);
                    mob.setPersistenceRequired();
                    world.addFreshEntity(mob);
                }
            } catch (Throwable problem) {
                if (turn == 0) unmade.add(name + ": " + problem);
            }
        }
        if (turn == 40) opened = System.currentTimeMillis();
        if (turn == SPELL - 2) focus.put(FOCUS.get(round), List.of(opened, System.currentTimeMillis()));
        turn = (turn + 1) % SPELL;
        if (turn == 0) {
            round++;
            clear(stall, 40);
        }
        return true;
    }

    private void save() throws IOException {
        report.put("focus", focus);
        report.put("zoo", Map.of("kinds", kinds.size(), "lived", lived, "unmade", unmade));
        report.put("patches", Patch.report());
        report.put("mobCosts", Census.mobs());
        report.put("machineCosts", Census.machines());
        report.put("faults", faults);
        Files.writeString(Path.of("scenes.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
    }

    private void finish() throws IOException {
        save();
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
                // Whatever the zoo brings, this much is known.
                save();
                return;
            }
            on = true;
            command("chronos on");
            Patch.clear();
            raise(1);
        } else if (machines == null && zoo()) return;
        else if (stall == null && workshop()) return;
        else if (study()) return;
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
