package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.concurrent.atomic.AtomicInteger;

/** Keeps a slow server from stretching what a player is doing. */
public final class PlayTurns {
    private static final long TURN = 50_000_000;
    private static final int LONGEST = 20;

    private PlayTurns() {}

    /** Packets a server has received and not handled. The game holds them back once it runs late. */
    public interface Inbox { AtomicInteger auramchronos$packets(); }

    // When the packet being handled reached the server. Only the server thread touches it.
    private static long arrival;

    /** Runs a packet handler that remembers when its packet arrived, not when the server got around to it. */
    public static void handle(long arrived, Runnable handler) {
        long outer = arrival;
        arrival = arrived;
        try {
            handler.run();
        } finally {
            arrival = outer;
        }
    }

    static boolean active(MinecraftServer server) { return MachineEngine.INSTALLED && MachineEngine.allows(server, "play"); }

    /** Between ticks, everything up to the last waiting packet runs, in the order it arrived. */
    public static boolean waiting(MinecraftServer server) {
        return ((Inbox) server).auramchronos$packets().get() > 0 && active(server);
    }

    /** Lets a chunk send what changed in it without waiting for the next tick. */
    public interface Publisher { void auramchronos$publish(int chunkX, int chunkZ); }

    /**
     * Whether a dig can be acknowledged now. The client drops its own guess when it hears back, so everything that
     * changed around the block is sent first.
     */
    public static boolean settle(ServerLevel world, BlockPos pos) {
        if (!active(world.getServer())) return false;
        var chunks = (Publisher) world.getChunkSource();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) chunks.auramchronos$publish((pos.getX() >> 4) + x, (pos.getZ() >> 4) + z);
        return true;
    }

    /** A client digs in real time. This counts the turns it took while the server was busy with one. */
    public static final class Watch {
        private long last;
        private long owed, began;

        /** The player started on a block. */
        public void begin(MinecraftServer server) { began = active(server) ? arrival : 0; }

        /** Turns the player spent on that block by their own clock, or zero when it is not known. */
        public int spent(MinecraftServer server) { return active(server) ? spent(arrival) : 0; }

        void begin(long now) { began = now; }
        int spent(long now) { return began == 0 || now <= began ? 0 : (int) Math.min(Integer.MAX_VALUE / 2, (now - began + TURN / 4) / TURN); }

        /** Turns to add to the one the game counts itself. */
        public int extra(MinecraftServer server) { return active(server) ? extra(System.nanoTime()) : idle(); }

        private int idle() {
            last = owed = 0;
            return 0;
        }

        int extra(long now) {
            if (last != 0) owed += now - last - TURN;
            last = now;
            // A server running ahead of the clock owes nothing, and a long freeze is not paid back all at once.
            owed = Math.max(0, Math.min(owed, LONGEST * TURN));
            int turns = (int) (owed / TURN);
            owed -= turns * TURN;
            return turns;
        }
    }
}
