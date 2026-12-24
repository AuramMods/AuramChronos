package art.arcane.auramchronos;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Only operator choices persist. A temporary handoff or server shutdown must not change them. */
final class ChronosPreferences extends SavedData {
    static final int MAX_WORKERS = 32;
    private Boolean enabled;
    private Integer workers;

    static ChronosPreferences of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(ChronosPreferences::load,
                ChronosPreferences::new, "auramchronos");
    }

    static ChronosPreferences load(CompoundTag tag) {
        var preferences = new ChronosPreferences();
        if (tag.contains("enabled", Tag.TAG_BYTE)) preferences.enabled = tag.getBoolean("enabled");
        if (tag.contains("workers", Tag.TAG_INT)) {
            int count = tag.getInt("workers");
            if (count >= 0 && count <= MAX_WORKERS) preferences.workers = count;
        }
        return preferences;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        if (enabled != null) tag.putBoolean("enabled", enabled);
        if (workers != null) tag.putInt("workers", workers);
        return tag;
    }

    boolean enabled() {
        return enabled != null ? enabled : Boolean.getBoolean("auramchronos.engine");
    }

    int workers() {
        if (workers != null) return workers;
        int count = Integer.getInteger("auramchronos.workers", Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        return Math.max(0, Math.min(MAX_WORKERS, count));
    }

    void enabled(boolean value) {
        if (enabled != null && enabled == value) return;
        enabled = value;
        setDirty();
    }

    void workers(int count) {
        if (count < 0 || count > MAX_WORKERS) throw new IllegalArgumentException("Invalid worker count");
        if (workers != null && workers == count) return;
        workers = count;
        setDirty();
    }
}
