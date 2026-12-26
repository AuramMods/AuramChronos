package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Ground;
import art.arcane.auramchronos.Patch;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Spirits look through their whole work area block by block, which can be a million of them. One that runs a machine and
 * finds no way to its storage starts over every other turn for as long as it has an order.
 */
public final class Occultism {
    private static final Patch PATCH = Patch.named("occultism");

    private Occultism() {}

    /** The places that hold something to look into. The mod asks each place for its block entity, and most have none. */
    public static Stream<BlockPos> machines(Level level, BlockPos from, BlockPos to, Supplier<Stream<BlockPos>> original) {
        return places(() -> Ground.holders(level, from, to), original, () -> original.get().filter(pos -> level.getBlockEntity(pos) != null).map(BlockPos::immutable).toList());
    }

    /** The logs in the area. The mod drops everything else first. */
    public static Stream<BlockPos> logs(Level level, BlockPos from, BlockPos to, Supplier<Stream<BlockPos>> original) {
        return places(() -> Ground.all(level, from, to, state -> state.is(BlockTags.LOGS)), original,
                () -> original.get().filter(pos -> level.getBlockState(pos).is(BlockTags.LOGS)).map(BlockPos::immutable).toList());
    }

    private static Stream<BlockPos> places(Supplier<List<BlockPos>> quick, Supplier<Stream<BlockPos>> original, Supplier<List<BlockPos>> naive) {
        if (!PATCH.on()) return original.get();
        var found = PATCH.checking() ? Sure.checked(PATCH, quick, naive, List::equals) : quick.get();
        return found == null ? original.get() : found.stream();
    }
}
