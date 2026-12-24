package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.function.IntSupplier;

/**
 * Lets one transfer over several slots of a container tell the neighbors once, right after the last slot. They were told
 * after every slot, and each time saw a state that was already on its way out.
 */
public final class Notices {
    private static volatile Notices open;

    private final Level level;
    private final BlockPos pos;
    private Runnable latest;

    private Notices(BlockEntity container) {
        level = container.getLevel();
        pos = container.getBlockPos();
    }

    static int together(BlockEntity container, IntSupplier transfer) {
        if (open != null) return transfer.getAsInt();
        var mine = open = new Notices(container);
        try {
            return transfer.getAsInt();
        } finally {
            open = null;
            if (mine.latest != null) mine.latest.run();
        }
    }

    /** Takes a container's notice while its transfer is still going on. False means it goes out now. */
    public static boolean held(Level level, BlockPos pos, Runnable notice) {
        var now = open;
        if (now == null || now.level != level || !now.pos.equals(pos)) return false;
        now.latest = notice;
        return true;
    }
}
