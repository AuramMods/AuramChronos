package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Ground;
import art.arcane.auramchronos.Patch;
import com.hollingsworth.arsnouveau.common.block.SourceBerryBush;
import com.hollingsworth.arsnouveau.common.block.tile.SourceJarTile;
import com.hollingsworth.arsnouveau.common.block.tile.WhirlisprigTile;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Helpers and machines around a base keep looking for bushes, plants, grass and jars, also when there are none. */
public final class ArsNouveau {
    private static final Patch PATCH = Patch.named("ars_nouveau");

    private ArsNouveau() {}

    /** A starbuncle wants any one ripe bush, by chance. Without a bush in the area no chance is rolled. */
    public static BlockPos berry(Level level, BlockPos center, Supplier<BlockPos> original) {
        return Sure.answer(PATCH, () -> Ground.none(level, center.offset(-10, -3, -10), center.offset(10, 3, 10), state -> state.getBlock() instanceof SourceBerryBush)
                ? Optional.<BlockPos>empty() : null, () -> Optional.ofNullable(original.get()), (quick, slow) -> slow.isEmpty()).orElse(null);
    }

    public static Stream<BlockPos> plants(Level level, BlockPos from, BlockPos to, Supplier<Stream<BlockPos>> original) {
        return blocks(level, from, to, state -> WhirlisprigTile.getScore(state) > 0, original);
    }

    public static Stream<BlockPos> grass(Level level, BlockPos from, BlockPos to, Supplier<Stream<BlockPos>> original) {
        return blocks(level, from, to, state -> state.is(Blocks.GRASS_BLOCK), original);
    }

    // The order stays the same, because the mod picks one of them by its place in the list.
    private static Stream<BlockPos> blocks(Level level, BlockPos from, BlockPos to, Predicate<BlockState> wanted, Supplier<Stream<BlockPos>> original) {
        if (!PATCH.on()) return original.get();
        Supplier<List<BlockPos>> quick = () -> Ground.all(level, from, to, wanted);
        var found = PATCH.checking() ? Sure.checked(PATCH, quick, () -> original.get().filter(pos -> wanted.test(level.getBlockState(pos))).map(BlockPos::immutable).toList(), List::equals) : quick.get();
        return found == null ? original.get() : found.stream();
    }

    /** The jars in reach of a machine that wants source. Most places in reach have no block entity at all. */
    public static Stream<BlockPos> jars(Level level, BlockPos center, int x, int y, int z, Supplier<Stream<BlockPos>> original) {
        if (!PATCH.on()) return original.get();
        Supplier<Boolean> quick = () -> {
            var holders = Ground.holders(level, center.offset(-x, -y, -z), center.offset(x, y, z));
            return holders == null ? null : holders.stream().noneMatch(pos -> level.getBlockEntity(pos) instanceof SourceJarTile);
        };
        var none = PATCH.checking() ? Sure.checked(PATCH, quick, () -> original.get().noneMatch(pos -> level.isLoaded(pos) && level.getBlockEntity(pos) instanceof SourceJarTile), Boolean::equals) : quick.get();
        return none != null && none ? Stream.empty() : original.get();
    }
}
