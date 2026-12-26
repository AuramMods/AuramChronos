package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Ground;
import art.arcane.auramchronos.Patch;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Two million block reads when a pair of bosses dies, and jars and trinkets that sort everything around them. */
public final class Terramity {
    private static final Patch PATCH = Patch.named("terramity");
    private static final Block PEDESTAL = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("terramity", "offering_pedestal"));

    private Terramity() {}

    /**
     * How far the search for an offering pedestal has to go. The mod reads every block within 63 and keeps the last
     * pedestal it meets. A smaller box with every pedestal in it gives the same one. Less than zero leaves the loop out.
     */
    public static int reach(LevelAccessor accessor, double x, double y, double z, int full, boolean upward) {
        if (!PATCH.on() || PEDESTAL == null || !(accessor instanceof Level level)) return full;
        var center = BlockPos.containing(x, y, z);
        Supplier<Integer> quick = () -> {
            var found = Ground.all(level, center.offset(-full, -full, -full), center.offset(full, full, full), state -> state.is(PEDESTAL));
            return found == null ? null : reach(found, center, upward);
        };
        var reach = PATCH.checking() ? Sure.checked(PATCH, quick, () -> {
            var found = new ArrayList<BlockPos>();
            for (var pos : BlockPos.betweenClosed(center.offset(-full, -full, -full), center.offset(full, full, full))) if (level.getBlockState(pos).is(PEDESTAL)) found.add(pos.immutable());
            return reach(found, center, upward);
        }, Integer::equals) : quick.get();
        return reach == null ? full : reach;
    }

    private static int reach(List<BlockPos> found, BlockPos center, boolean upward) {
        int reach = -1;
        for (var pos : found) reach = Math.max(reach, upward ? Math.abs(pos.getY() - center.getY())
                : Math.max(Math.abs(pos.getX() - center.getX()), Math.abs(pos.getZ() - center.getZ())));
        return reach;
    }

    /** A fairy jar only does something for players. */
    public static List<Entity> players(LevelAccessor level, AABB area, Supplier<List<Entity>> original) {
        return some(() -> {
            var found = new ArrayList<Entity>();
            for (var player : level.players()) if (player.getBoundingBox().intersects(area)) found.add(player);
            return found;
        }, original, Player.class::isInstance);
    }

    /** Two trinkets only do something to living things. */
    public static List<Entity> living(LevelAccessor level, AABB area, Supplier<List<Entity>> original) {
        return some(() -> new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class, area, living -> true)), original, LivingEntity.class::isInstance);
    }

    // The mod sorts by distance afterwards, so only who is in the list matters.
    private static List<Entity> some(Supplier<List<Entity>> quick, Supplier<List<Entity>> original, Predicate<Entity> wanted) {
        return Sure.answer(PATCH, quick, original, (few, many) -> new HashSet<>(few).equals(new HashSet<>(many.stream().filter(wanted).toList())));
    }
}
