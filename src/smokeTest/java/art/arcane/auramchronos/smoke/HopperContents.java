package art.arcane.auramchronos.smoke;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class HopperContents {
    public static final boolean ENABLED = System.getProperty("lab.hopperContents") != null;
    public enum Mode { NATIVE, CHECK, DIRECT }
    public static final class Reads {
        public final Mode mode;
        private int calls, empty, checked, direct;

        private Reads(Mode mode) { this.mode = mode; }

        public boolean record(boolean result) {
            calls++;
            if (result) empty++;
            if (mode == Mode.CHECK) checked++;
            if (mode == Mode.DIRECT) direct++;
            return result;
        }
    }

    private final Mode[] schedule;
    private final IdentityHashMap<BlockEntity, Reads> stations = new IdentityHashMap<>();
    private final Map<String, Reads> rows = new LinkedHashMap<>();
    private Mode mode;

    HopperContents(int windows) {
        schedule = Arrays.stream(System.getProperty("lab.hopperContents").split(",", -1))
                .map(Mode::valueOf).toArray(Mode[]::new);
        if (schedule.length != windows) throw new IllegalArgumentException("Expected one hopper read mode per window");
    }

    void begin(int phase) {
        stations.clear();
        rows.clear();
        mode = schedule[phase];
    }

    void register(BlockEntity machine, String row) {
        if (machine.getClass() != HopperBlockEntity.class) throw new AssertionError("Expected vanilla hopper");
        stations.put(machine, rows.computeIfAbsent(row, ignored -> new Reads(mode)));
    }

    void reset() {
        for (var row : rows.values()) row.calls = row.empty = row.checked = row.direct = 0;
    }

    Map<String, Reads> counts() { return rows; }

    public static Reads lookup(HopperBlockEntity hopper) {
        if (!ENABLED || !(hopper.getLevel() instanceof ServerLevel world) || !world.getServer().isSameThread()) return null;
        var workshop = ChronosLab.workshop();
        return workshop == null ? null : workshop.contents.stations.get(hopper);
    }
}
