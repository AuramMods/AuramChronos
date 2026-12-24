package art.arcane.auramchronos;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Lets the server carry on while RoadArchitect plans roads. It made the server wait twice. First for the disk, once for
 * every place that might hold a structure. Those reads now leave together and the round starts over when they are back.
 * Then for its own threads to find every path. Its method now ends before that wait. It is entered again when the paths
 * are ready, finds nothing new to search for, and does its own bookkeeping with them.
 */
public final class Roads {
    /** One place RoadArchitect wants to look at. */
    public interface Spot { ChunkPos auramchronos$pos(); }

    /** Ends a round that has to start over. It carries no trace because it is not a failure. */
    private static final class Later extends Error {
        Later() { super("waiting for the disk", null, false, false); }
    }
    private static final Later LATER = new Later();

    private record Saved(CollectFields fields, CompletableFuture<Void> read) {}

    /** One round for one player or chunk, waiting for what is saved around it. */
    private static final class Round {
        private final ServerLevel world;
        private final Runnable original;
        private Long2ObjectOpenHashMap<Saved> saved;
        Round(ServerLevel world, Runnable original) {
            this.world = world;
            this.original = original;
        }
    }

    private static final class Search {
        private final Runnable resume;
        private List<CompletableFuture<?>> paths;
        // Something asked for this world again in the meantime. New places may have turned up.
        private boolean again;
        Search(Runnable resume) { this.resume = resume; }
    }

    // Only the server thread touches any of this.
    private static final List<Round> rounds = new ArrayList<>();
    private static final Map<ServerLevel, Search> searches = new IdentityHashMap<>();
    private static Round round;
    private static Search entering, resuming;
    private static volatile Thread owner;

    private Roads() {}

    private static boolean workers(MinecraftServer server) {
        var runtime = Chronos.owner(server);
        return MachineEngine.INSTALLED && runtime != null && runtime.workers() > 0;
    }

    /** Runs one round of RoadArchitect. The first one in a new world has to finish before the world goes on. */
    public static void round(ServerLevel world, boolean first, Runnable original) {
        if (first || !world.getServer().isSameThread() || round != null || !workers(world.getServer())) original.run();
        else run(new Round(world, original));
    }

    private static void run(Round next) {
        round = next;
        owner = Thread.currentThread();
        try {
            next.original.run();
        } catch (Later later) {
            rounds.add(next);
        } finally {
            round = null;
            owner = null;
        }
    }

    /** Called with every place a round will look at. Sends for what is saved there, and ends the round if that takes a moment. */
    public static void look(ServerLevel world, List<?> spots) {
        if (round == null || round.world != world || round.saved != null || !world.getServer().isSameThread()) return;
        var disk = world.getChunkSource().chunkScanner();
        var saved = new Long2ObjectOpenHashMap<Saved>();
        for (var spot : spots) {
            var pos = ((Spot) spot).auramchronos$pos();
            if (saved.containsKey(pos.toLong())) continue;
            // The same fields the game reads to tell which structures begin in a chunk.
            var fields = new CollectFields(new FieldSelector(IntTag.TYPE, "DataVersion"), new FieldSelector("Level", "Structures", CompoundTag.TYPE, "Starts"),
                    new FieldSelector("structures", CompoundTag.TYPE, "starts"));
            saved.put(pos.toLong(), new Saved(fields, disk.scanChunk(pos, fields)));
        }
        round.saved = saved;
        if (!read(round)) throw LATER;
    }

    private static boolean read(Round round) {
        for (var saved : round.saved.values()) if (!saved.read.isDone()) return false;
        return true;
    }

    /** Answers a read of a chunk from what was already fetched for this round, or returns null. */
    public static CompletableFuture<Void> saved(ChunkPos pos, StreamTagVisitor reader) {
        if (owner != Thread.currentThread() || round == null || round.saved == null) return null;
        var saved = round.saved.get(pos.toLong());
        if (saved == null || !saved.read.isDone() || saved.read.isCompletedExceptionally()) return null;
        // Nothing is saved there yet, so there is nothing to show the reader.
        if (saved.fields.getResult() instanceof CompoundTag tag) tag.acceptAsRoot(reader);
        return CompletableFuture.completedFuture(null);
    }

    /** Wraps the search for paths. While one is out for this world, another is only noted. */
    public static void search(ServerLevel world, Runnable original) {
        if (resuming != null || round == null || !world.getServer().isSameThread()) {
            original.run();
            return;
        }
        var out = searches.get(world);
        if (out != null) {
            out.again = true;
            return;
        }
        entering = new Search(original);
        try {
            original.run();
            if (entering.paths != null) searches.put(world, entering);
        } finally {
            entering = null;
        }
    }

    /** Whether the search is being entered again only to finish. */
    public static boolean finishing(ServerLevel world) { return resuming != null && world.getServer().isSameThread(); }

    /** Called right before the wait. True ends the search here. When finishing, it hands over the paths instead. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static boolean leaves(ServerLevel world, List paths) {
        if (!world.getServer().isSameThread()) return false;
        if (resuming != null) {
            paths.addAll(resuming.paths);
            return false;
        }
        if (entering == null || ((List<CompletableFuture<?>>) paths).stream().allMatch(CompletableFuture::isDone)) return false;
        entering.paths = List.copyOf((List<CompletableFuture<?>>) paths);
        return true;
    }

    static void turn() {
        for (var next : List.copyOf(rounds)) if (read(next)) {
            rounds.remove(next);
            run(next);
        }
        for (var entry : new ArrayList<>(searches.entrySet())) if (entry.getValue().paths.stream().allMatch(CompletableFuture::isDone)) finish(entry.getKey(), entry.getValue());
    }

    /** Finishes whatever is out the way RoadArchitect always did. A save then holds the same roads it would have held. */
    static void close() {
        for (var entry : new ArrayList<>(searches.entrySet())) {
            entry.getValue().again = false;
            entry.getValue().paths.forEach(path -> path.handle((found, problem) -> null).join());
            finish(entry.getKey(), entry.getValue());
        }
        var left = List.copyOf(rounds);
        rounds.clear();
        left.forEach(next -> next.original.run());
    }

    private static void finish(ServerLevel world, Search search) {
        searches.remove(world);
        resuming = search;
        try {
            search.resume.run();
        } catch (RuntimeException problem) {
            // RoadArchitect catches this around the whole round and carries on. By now that round is over.
            com.mojang.logging.LogUtils.getLogger().error("RoadArchitect could not finish its road search", problem);
        } finally {
            resuming = null;
        }
        if (search.again) run(new Round(world, () -> search(world, search.resume)));
    }
}
