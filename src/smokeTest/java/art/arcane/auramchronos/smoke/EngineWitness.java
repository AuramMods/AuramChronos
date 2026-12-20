package art.arcane.auramchronos.smoke;

import com.google.gson.Gson;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EngineWitness {
    private record Key(String type, String target, String operation) {}
    private record Evidence(Key key, String fixture, List<String> cases, Counts original, Counts engine) {}
    static final class Counts {
        int bound, bodies;
        final Map<String, Integer> effects = new LinkedHashMap<>();
        int count(String name) { return effects.getOrDefault(name, 0); }
    }
    private final Map<Key, Evidence> records = new LinkedHashMap<>();
    private final Map<BlockEntity, Counts> observed = new IdentityHashMap<>();
    private boolean enabled;

    void begin(boolean enabled) {
        this.enabled = enabled;
    }

    void end() { observed.clear(); }

    Counts watch(BlockEntity owner, Object fixture, String... cases) {
        var key = new Key(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(owner.getType()).toString(),
                BuiltInRegistries.BLOCK.getKey(owner.getBlockState().getBlock()).toString(), "server");
        var row = records.computeIfAbsent(key, ignored -> new Evidence(key, fixture.getClass().getSimpleName(),
                List.of(cases), new Counts(), new Counts()));
        var counts = enabled ? row.engine : row.original;
        observed.put(owner, counts);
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
        for (var row : records.values()) {
            if (row.original.bound == 0 || row.original.bodies == 0 || row.engine.bound == 0 || row.engine.bodies != 0)
                throw new AssertionError("Missing native or engine ownership: " + new Gson().toJson(row));
        }
        Files.writeString(Path.of("engine-witness.json"), new Gson().toJson(records.values()));
    }
}
