package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.smoke.mixin.ChronosTickerAccess;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EngineWitness {
    private record Key(String type, String target, String operation) {}
    private enum Mode { MODEL, BOUNDARY, MIXED, STORAGE, SCHEDULED, MENU, EVENT, SERVICE }
    private record Evidence(Key key, String fixture, List<String> cases, Mode mode, String hostEffect, Counts original, Counts engine) {}
    static final class Counts {
        int observed, bound, bodies;
        final Map<String, Integer> effects = new LinkedHashMap<>();
        int count(String name) { return effects.getOrDefault(name, 0); }
    }
    private final Map<Key, Evidence> records = new LinkedHashMap<>();
    private final Map<BlockEntity, Counts> observed = new IdentityHashMap<>();
    private final Map<Object, Counts> services = new IdentityHashMap<>();
    private final Map<BlockPos, Counts> scheduled = new LinkedHashMap<>();
    private boolean enabled;

    void begin(boolean enabled) {
        this.enabled = enabled;
    }

    void end() {
        observed.clear();
        services.clear();
        scheduled.clear();
    }

    Counts service(Object owner, String target, String operation, Object fixture, String... cases) {
        var key = new Key(owner.getClass().getName(), target, operation);
        var counts = evidence(key, fixture, Mode.SERVICE, null, cases);
        services.put(owner, counts);
        return counts;
    }

    void service(Object owner, String action) {
        var counts = services.get(owner);
        if (counts == null) return;
        switch (action) {
            case "request" -> counts.bound++;
            case "body" -> counts.bodies++;
            default -> counts.effects.merge(action, 1, Integer::sum);
        }
    }

    Counts watch(BlockEntity owner, Object fixture, String... cases) {
        return record(owner, fixture, Mode.MODEL, null, cases);
    }

    Counts boundary(BlockEntity owner, Object fixture, String hostEffect, String... cases) {
        return record(owner, fixture, Mode.BOUNDARY, hostEffect, cases);
    }

    Counts mixed(BlockEntity owner, Object fixture, String hostEffect, String... cases) {
        return record(owner, fixture, Mode.MIXED, hostEffect, cases);
    }

    Counts storage(BlockEntity owner, Object fixture, String... cases) {
        verifyUnticked(owner);
        return record(owner, fixture, Mode.STORAGE, null, cases);
    }

    Counts menu(String target, Object fixture, String... cases) {
        return evidence(new Key("", target, "menu"), fixture, Mode.MENU, null, cases);
    }

    static void verifyUnticked(BlockEntity owner) {
        var world = owner.getLevel();
        var pos = owner.getBlockPos();
        if (world.getBlockEntity(pos) != owner || owner.getBlockState().getTicker(world, owner.getType()) != null
                || ((ChronosTickerAccess) world.getChunkAt(pos)).chronosSmoke$tickers().containsKey(pos))
            throw new AssertionError("Expected live storage without a server slot: " + owner.getBlockState());
    }

    private Counts record(BlockEntity owner, Object fixture, Mode mode, String hostEffect, String... cases) {
        var counts = evidence(owner, "server", fixture, mode, hostEffect, cases);
        observed.put(owner, counts);
        return counts;
    }

    void scheduled(BlockEntity owner, String operation, Object fixture, String... cases) {
        scheduled.put(owner.getBlockPos(), evidence(owner, operation, fixture, Mode.SCHEDULED, null, cases));
    }

    Counts event(BlockEntity owner, String operation, Object fixture, String... cases) {
        var counts = evidence(owner, operation, fixture, Mode.EVENT, null, cases);
        scheduled.put(owner.getBlockPos(), counts);
        return counts;
    }

    void selected(BlockPos pos, boolean body) {
        var counts = scheduled.get(pos);
        if (counts == null) return;
        if (body) counts.bodies++;
        else counts.bound++;
    }

    private Counts evidence(BlockEntity owner, String operation, Object fixture, Mode mode, String hostEffect, String... cases) {
        var key = new Key(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(owner.getType()).toString(),
                BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock()).toString(), operation);
        return evidence(key, fixture, mode, hostEffect, cases);
    }

    private Counts evidence(Key key, Object fixture, Mode mode, String hostEffect, String... cases) {
        var row = records.computeIfAbsent(key, ignored -> new Evidence(key, fixture.getClass().getSimpleName(),
                List.of(cases), mode, hostEffect, new Counts(), new Counts()));
        var counts = enabled ? row.engine : row.original;
        counts.observed++;
        return counts;
    }

    void visit(BlockEntity owner, boolean body) {
        var counts = observed.get(owner);
        if (counts == null) return;
        if (body) counts.bodies++;
        else counts.bound++;
    }

    void effect(BlockEntity owner, String name) {
        var counts = observed.get(owner);
        if (counts != null) counts.effects.merge(name, 1, Integer::sum);
    }

    void write() throws IOException {
        var invalid = new ArrayList<Evidence>();
        for (var row : records.values()) {
            boolean valid = switch (row.mode) {
                case SERVICE -> row.original.bound > 0 && row.original.bodies > row.engine.bodies && row.original.count("worked") > 0
                        && (row.key.operation.equals("charge") || row.original.count("commit") > 0)
                        // With workers a bus may come back for its answer. The fixture itself checks what was moved.
                        && (EngineReplay.EXACT || row.key.operation.equals("charge")
                        ? row.original.bound == row.engine.bound && row.original.effects.equals(row.engine.effects)
                        : row.engine.count("worked") > 0 && row.engine.count("commit") > 0);
                case EVENT -> row.original.bodies > 0 && row.engine.bodies == 0 && row.original.bound == row.engine.bound
                        && row.original.effects.equals(row.engine.effects);
                case MENU -> !row.original.effects.isEmpty() && row.original.effects.equals(row.engine.effects);
                case SCHEDULED -> row.original.bound > 0 && row.original.bodies == row.original.bound
                        && row.engine.bound == row.original.bound && row.engine.bodies == 0;
                case STORAGE -> row.original.bound == 0 && row.engine.bound == 0 && row.original.bodies == 0 && row.engine.bodies == 0;
                case MIXED -> row.original.bound > row.engine.bound && row.engine.bound > 0
                        && row.original.bodies > row.engine.bodies && row.engine.bodies > 0
                        && row.original.count(row.hostEffect) > 0 && row.original.count(row.hostEffect) == row.engine.count(row.hostEffect);
                case MODEL, BOUNDARY -> row.original.bound > 0 && row.original.bodies > 0 && row.engine.bound > 0
                        && row.engine.bodies == (row.mode == Mode.MODEL ? 0 : row.engine.count(row.hostEffect));
            };
            if (!valid || row.original.observed == 0 || row.original.observed != row.engine.observed)
                invalid.add(row);
        }
        if (!invalid.isEmpty()) throw new AssertionError("Missing native or engine ownership: " + new Gson().toJson(invalid));
        Files.writeString(Path.of("engine-witness.json"), new Gson().toJson(records.values()));
    }
}
