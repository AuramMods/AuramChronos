package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Ground;
import art.arcane.auramchronos.Patch;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** An idle redcap reads every block within eight of it for TNT to light, every other turn. */
public final class TwilightForest {
    private static final Patch PATCH = Patch.named("twilightforest");
    // The mod goes along z first, then up, then along x, and takes the first it meets.
    private static final Comparator<BlockPos> FIRST = Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ);

    private TwilightForest() {}

    @Nullable public static BlockPos tnt(Level level, BlockPos center, int range, Supplier<BlockPos> original) {
        return Sure.answer(PATCH, () -> {
            var found = Ground.all(level, center.offset(-range, -range, -range), center.offset(range, range, range), state -> state.is(Blocks.TNT));
            return found == null ? null : found.stream().min(FIRST);
        }, () -> Optional.ofNullable(original.get()), Objects::equals).orElse(null);
    }
}
