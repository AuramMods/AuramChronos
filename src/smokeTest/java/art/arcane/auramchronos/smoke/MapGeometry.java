package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public final class MapGeometry {
    public static final boolean ENABLED = System.getProperty("lab.mapGeometry") != null;
    private static final ThreadLocal<MapGeometry> ACTIVE = new ThreadLocal<>();
    private static final int CELLS = 128 * 128;

    enum Mode { NATIVE, CHECK, MEMO }
    record Counts(Mode mode, int reads, int hits, int conflicts) {}

    private final BiomeManager manager;
    private final Mode mode;
    private final int scale;
    private final long[] keys = new long[CELLS];
    private final byte[] corners = new byte[CELLS];
    private final ByteBuffer proof = Boolean.getBoolean("lab.mapProof") ? ByteBuffer.allocate(32 << 20) : null;
    private int reads, hits, conflicts;

    MapGeometry(BiomeManager manager, int scale, Mode mode) {
        if (manager.getClass() != BiomeManager.class) throw new AssertionError("Expected a vanilla biome manager");
        this.manager = manager;
        this.scale = scale;
        this.mode = mode;
    }

    void run(Runnable update) {
        if (ACTIVE.get() != null) throw new AssertionError("Nested held map probe");
        ACTIVE.set(this);
        try {
            update.run();
        } finally {
            ACTIVE.remove();
        }
    }

    public static MapGeometry active(Object manager) {
        var probe = ACTIVE.get();
        return probe != null && probe.manager == manager ? probe : null;
    }

    private int slot(BlockPos pos) {
        return ((pos.getX() >> scale) & 127) * 128 + ((pos.getZ() >> scale) & 127);
    }

    public Holder<Biome> lookup(BlockPos pos) {
        if (mode != Mode.MEMO) return null;
        int slot = slot(pos);
        int corner = corners[slot] - 1;
        if (corner < 0 || keys[slot] != pos.asLong()) return null;
        int quartX = ((pos.getX() - 2) >> 2) + (corner >> 2);
        int quartY = ((pos.getY() - 2) >> 2) + ((corner >> 1) & 1);
        int quartZ = ((pos.getZ() - 2) >> 2) + (corner & 1);
        hits++;
        record(pos, quartX, quartY, quartZ);
        var biome = manager.getNoiseBiomeAtQuart(quartX, quartY, quartZ);
        if (biome == null) throw new AssertionError("Live biome source returned null");
        return biome;
    }

    public void computed(BlockPos pos, int quartX, int quartY, int quartZ) {
        record(pos, quartX, quartY, quartZ);
        if (mode == Mode.NATIVE) return;
        int offsetX = quartX - ((pos.getX() - 2) >> 2);
        int offsetY = quartY - ((pos.getY() - 2) >> 2);
        int offsetZ = quartZ - ((pos.getZ() - 2) >> 2);
        if (((offsetX | offsetY | offsetZ) & ~1) != 0) throw new AssertionError("Invalid biome corner");
        byte value = (byte) (1 + (offsetX << 2) + (offsetY << 1) + offsetZ);
        int slot = slot(pos);
        long key = pos.asLong();
        if (corners[slot] != 0) {
            if (keys[slot] == key) {
                if (mode != Mode.CHECK || corners[slot] != value) throw new AssertionError("Biome geometry diverged");
                hits++;
                return;
            }
            conflicts++;
        }
        keys[slot] = key;
        corners[slot] = value;
    }

    private void record(BlockPos pos, int quartX, int quartY, int quartZ) {
        long key = pos.asLong();
        if (BlockPos.getX(key) != pos.getX() || BlockPos.getY(key) != pos.getY() || BlockPos.getZ(key) != pos.getZ())
            throw new AssertionError("Position outside packed range");
        reads++;
        if (proof != null) proof.putLong(key).putLong(BlockPos.asLong(quartX, quartY, quartZ));
    }

    Counts observe(byte[] colors) {
        if (proof != null) proof.put(colors);
        var counts = new Counts(mode, reads, hits, conflicts);
        reads = hits = conflicts = 0;
        return counts;
    }

    void finish(String prefix) throws IOException {
        if (proof == null) return;
        try (var output = Files.newOutputStream(Path.of(prefix + "-geometry.bin"))) {
            output.write(proof.array(), 0, proof.position());
        }
    }
}
