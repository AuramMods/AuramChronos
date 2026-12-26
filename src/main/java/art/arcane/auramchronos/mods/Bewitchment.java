package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Ground;
import art.arcane.auramchronos.Patch;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Whoever takes damage near a certain glyph takes none, so Bewitchment looks at the 35,937 blocks around everything that
 * is hit, burned or poisoned. It does the same for a sigil after a fall and for every harmful effect. There is hardly
 * ever a glyph, and the mod keeps a list of the sigils.
 */
public final class Bewitchment {
    private static final Patch PATCH = Patch.named("bewitchment");
    private static final ClassValue<Boolean> GLYPH = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) { return type.getName().equals("moriyashiine.bewitchment.common.block.GlyphBlock"); }
    };
    /** The order in which the mod walks its cube. */
    private static final Comparator<BlockPos> WALK = Comparator.<BlockPos>comparingInt(BlockPos::getX).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ);
    @Nullable private static final MethodHandle STATE, SIGILS;
    static {
        MethodHandle state = null, sigils = null;
        try {
            var type = Class.forName("moriyashiine.bewitchment.common.world.BWWorldState", true, Bewitchment.class.getClassLoader());
            state = MethodHandles.publicLookup().findStatic(type, "get", MethodType.methodType(type, Level.class));
            sigils = MethodHandles.publicLookup().findGetter(type, "potentialSigils", List.class);
        } catch (ReflectiveOperationException missing) {
            LogUtils.getLogger().warn("Chronos cannot read Bewitchment's list of sigils: {}", missing.toString());
        }
        STATE = state;
        SIGILS = sigils;
    }

    /** How far these searches go. The mod looks for other things too, but not as far. */
    private static final int REACH = 16;
    /** Whose damage or effect the server is working out. */
    @Nullable private static LivingEntity asked;

    private Bewitchment() {}

    private static boolean ours(LivingEntity living) { return living.level() instanceof ServerLevel world && world.getServer().isSameThread(); }

    /** Works out a hit or an effect. Any search in it is about this one. */
    public static <Result> Result about(LivingEntity living, Supplier<Result> original) {
        return PATCH.on() && ours(living) ? with(living, original) : original.get();
    }

    private static <Result> Result with(@Nullable LivingEntity living, Supplier<Result> work) {
        var outer = asked;
        asked = living;
        try {
            return work.get();
        } finally {
            asked = outer;
        }
    }

    /** Null when the search is about something else. */
    @Nullable private static Level place(BlockPos origin, int radius) {
        var living = asked;
        return living != null && radius == REACH && ours(living) && origin.equals(living.blockPosition()) ? living.level() : null;
    }

    /** The glyphs around that prevent damage. */
    public static Set<BlockPos> glyphs(BlockPos origin, int radius, Predicate<BlockPos> wanted, Supplier<Set<BlockPos>> original) {
        var level = place(origin, radius);
        return level == null ? original.get() : Sure.answer(PATCH, () -> {
            var glyphs = Ground.all(level, origin.offset(-radius, -radius, -radius), origin.offset(radius, radius, radius), state -> GLYPH.get(state.getBlock().getClass()));
            return glyphs == null ? null : chosen(glyphs, wanted);
        }, original, Set::equals);
    }

    /** The nearest sigil of the kind the mod is after. */
    public static BlockPos sigil(BlockPos origin, int radius, Predicate<BlockPos> wanted, Supplier<BlockPos> original) {
        var level = place(origin, radius);
        return level == null ? original.get() : Sure.answer(PATCH, () -> {
            var places = sigils(level);
            return places == null ? null : Optional.ofNullable(nearest(places, origin, radius, wanted));
            // The original goes through the other search, which would take this for a question about glyphs.
        }, () -> with(null, () -> Optional.ofNullable(original.get())), Optional::equals).orElse(null);
    }

    @SuppressWarnings("unchecked")
    @Nullable private static List<Long> sigils(Level level) {
        if (STATE == null || SIGILS == null) return null;
        try {
            return (List<Long>) SIGILS.invoke(STATE.invoke(level));
        } catch (Throwable problem) {
            throw new IllegalStateException(problem);
        }
    }

    @Nullable static BlockPos nearest(List<Long> places, BlockPos origin, int radius, Predicate<BlockPos> wanted) {
        List<BlockPos> near = null;
        for (long packed : places) {
            var pos = BlockPos.of(packed);
            if (Math.abs(pos.getX() - origin.getX()) > radius || Math.abs(pos.getY() - origin.getY()) > radius || Math.abs(pos.getZ() - origin.getZ()) > radius) continue;
            if (near == null) near = new ArrayList<>();
            near.add(pos);
        }
        if (near == null) return null;
        // Of two that are equally near the mod takes the one its set names first.
        BlockPos nearest = null;
        for (var pos : chosen(near, wanted)) if (nearest == null || pos.distSqr(origin) < nearest.distSqr(origin)) nearest = pos;
        return nearest;
    }

    private static Set<BlockPos> chosen(List<BlockPos> places, Predicate<BlockPos> wanted) {
        var chosen = new HashSet<BlockPos>();
        if (places.isEmpty()) return chosen;
        places.sort(WALK);
        for (var pos : places) if (wanted.test(pos)) chosen.add(pos);
        return chosen;
    }
}
