package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import art.arcane.auramchronos.Roster;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Avoids the Bosses' Rises cinematic query when no boss of any relevant class is loaded in this world. */
public final class BossesRise {
    private static final Patch PATCH = Patch.named("block_factorys_bosses");
    private static final ResourceLocation[] BOSS_IDS = {
            id("infernal_dragon"), id("yeti"), id("underworld_knight"), id("sandworm")};
    private static Class<?>[] bossClasses;

    private BossesRise() {}

    private static ResourceLocation id(String name) { return new ResourceLocation("block_factorys_bosses", name); }

    /** Keeps the patch conservative if a registry is incomplete during startup or a pack changes an entity id. */
    private static Class<?>[] bossClasses() {
        if (bossClasses != null) return bossClasses;
        var found = new Class<?>[BOSS_IDS.length];
        for (int index = 0; index < found.length; index++) {
            EntityType<?> type = ForgeRegistries.ENTITY_TYPES.getValue(BOSS_IDS[index]);
            if (type == null) return null;
            found[index] = type.getBaseClass();
        }
        return bossClasses = found;
    }

    static {
        Patch.whenStopped(() -> bossClasses = null);
    }

    /** The original list, or an empty list when no query-visible Bosses' Rises boss can exist in this world. */
    public static List<Entity> entities(LevelAccessor accessor, Class<Entity> type, AABB area, Predicate<Entity> filter,
                                        Supplier<List<Entity>> original) {
        if (!PATCH.on() || !(accessor instanceof ServerLevel world) || !world.getServer().isSameThread()) return original.get();
        var classes = bossClasses();
        if (classes == null) return original.get();
        if (!PATCH.checking()) return Roster.nobody(world, classes) ? List.of() : original.get();

        long start = System.nanoTime();
        boolean nobody = Roster.nobody(world, classes);
        long middle = System.nanoTime();
        if (!nobody) return original.get();
        long nativeStart = System.nanoTime();
        var found = original.get();
        long end = System.nanoTime();
        PATCH.compare(middle - start, end - nativeStart);
        if (!Roster.nobody(found, classes)) PATCH.wrong(() -> "Bosses' Rises found a boss missing from the roster");
        return found;
    }
}
