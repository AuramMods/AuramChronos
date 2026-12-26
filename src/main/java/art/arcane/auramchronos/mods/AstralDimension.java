package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import art.arcane.auramchronos.Roster;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;

/** Four checks that run every turn for every living thing or every player, whether or not they are near anything of this mod. */
public final class AstralDimension {
    private static final Patch PATCH = Patch.named("astral_dimension");
    private static final Block CACTUS = block("fiery_cactus"), LARGE_CACTUS = block("large_fiery_cactus");
    private static final Item HELMET = ForgeRegistries.ITEMS.getValue(id("supreme_helmet"));
    private static final EntityType<?> GIANT = ForgeRegistries.ENTITY_TYPES.getValue(id("void_giant")), OOGBUG = ForgeRegistries.ENTITY_TYPES.getValue(id("oogbug"));

    private AstralDimension() {}

    private static ResourceLocation id(String name) { return new ResourceLocation("astral_dimension", name); }
    private static Block block(String name) { return ForgeRegistries.BLOCKS.getValue(id(name)); }
    private static boolean cactus(BlockState state) { return state.is(CACTUS) || state.is(LARGE_CACTUS); }

    /** Sets whoever stands beside a fiery cactus on fire. It reads its four neighbours twice each. */
    public static void cactus(LevelAccessor level, double x, double y, double z, Runnable original) {
        Sure.unless(PATCH, () -> !beside(level, x, y, z), () -> beside(level, x, y, z), original);
    }

    private static boolean beside(LevelAccessor level, double x, double y, double z) {
        return cactus(level.getBlockState(BlockPos.containing(x - 1, y, z))) || cactus(level.getBlockState(BlockPos.containing(x + 1, y, z)))
                || cactus(level.getBlockState(BlockPos.containing(x, y, z - 1))) || cactus(level.getBlockState(BlockPos.containing(x, y, z + 1)));
    }

    /** Everything alive looks for the nearest player within twenty blocks to see whether they wear one helmet. */
    public static void helmet(LevelAccessor accessor, double x, double y, double z, Runnable original) {
        if (!(accessor instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            original.run();
            return;
        }
        Sure.unless(PATCH, () -> !worn(level), () -> level.getEntitiesOfClass(Player.class, AABB.ofSize(new Vec3(x, y, z), 40, 40, 40)).stream()
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(x, y, z))).filter(AstralDimension::wears).isPresent(), original);
    }

    private static boolean wears(Player player) { return player.getItemBySlot(EquipmentSlot.HEAD).is(HELMET); }

    @Nullable private static ServerLevel seen;
    private static int seenAt;
    private static boolean worn;
    static { Patch.whenStopped(() -> seen = null); }

    /** Whether anyone in this world wears it, looked up once a turn. Whoever puts it on later counts from the next one. */
    private static boolean worn(ServerLevel level) {
        int now = level.getServer().getTickCount();
        if (seen == level && seenAt == now) return worn;
        seen = level;
        seenAt = now;
        worn = false;
        for (var player : level.players()) if (wears(player)) worn = true;
        return worn;
    }

    public static void giant(LevelAccessor level, double x, double y, double z, Runnable original) { near(level, x, y, z, 100, GIANT, original); }
    public static void oogbug(LevelAccessor level, double x, double y, double z, Runnable original) { near(level, x, y, z, 5, OOGBUG, original); }

    private static void near(LevelAccessor accessor, double x, double y, double z, double size, EntityType<?> kind, Runnable original) {
        var area = AABB.ofSize(new Vec3(x, y, z), size, size, size);
        Sure.unless(PATCH, () -> accessor instanceof Level level && Roster.nobody(level, area, kind),
                () -> !accessor.getEntitiesOfClass(Entity.class, area, entity -> entity.getType() == kind).isEmpty(), original);
    }
}
