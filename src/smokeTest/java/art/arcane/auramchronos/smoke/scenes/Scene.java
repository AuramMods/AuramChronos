package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * One mod doing the thing a patch might have broken, in a plot of its own. It runs with Chronos off and then on, and
 * has to end the same way both times. Name the class after the mod and list it in {@link Scenes}.
 */
public interface Scene {
    /** Half the width of a plot. Stay inside it. */
    int REACH = 20;
    /** Turns a scene has to come to its end. */
    int PATIENCE = 900;

    /** The mod this needs. Without it the scene is left out. */
    String mod();

    /** Sets everything up. The floor is flat grass and the given block is the first free one above its middle. */
    void build(ServerLevel world, BlockPos middle) throws Exception;

    /** Called every turn after that. Returns what happened once it has, and null until then. Throw if it went wrong. */
    String watch(ServerLevel world, BlockPos middle, int turn) throws Exception;
}
