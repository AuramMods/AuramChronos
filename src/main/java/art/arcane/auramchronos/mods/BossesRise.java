package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import art.arcane.auramchronos.Roster;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.AABB;
import net.unusual.blockfactorysbosses.init.BlockFactorysBossesModEntities;

import java.util.List;
import java.util.function.Supplier;

/** Every player looks at everything within sixteen blocks, every turn, for four bosses in the middle of their entrance. */
public final class BossesRise {
    private static final Patch PATCH = Patch.named("block_factorys_bosses");
    /** An area search can meet a larger box than the one a resized boss walks with. */
    private static final double SPARE = 16;

    private BossesRise() {}

    private static final class Bosses {
        private static final EntityType<?>[] ALL = {BlockFactorysBossesModEntities.INFERNAL_DRAGON.get(), BlockFactorysBossesModEntities.YETI.get(),
                BlockFactorysBossesModEntities.UNDERWORLD_KNIGHT.get(), BlockFactorysBossesModEntities.SANDWORM.get()};
    }

    public static List<Entity> around(LevelAccessor level, AABB area, Supplier<List<Entity>> original) {
        if (!PATCH.on() || !(level instanceof ServerLevel world)) return original.get();
        if (!PATCH.checking()) return Roster.nobody(world, area.inflate(SPARE), Bosses.ALL) ? List.of() : original.get();
        long start = System.nanoTime();
        boolean nobody = Roster.nobody(world, area.inflate(SPARE), Bosses.ALL);
        long middle = System.nanoTime();
        var found = original.get();
        PATCH.compare(middle - start, nobody ? System.nanoTime() - middle : 0);
        if (nobody) for (var entity : found) for (var boss : Bosses.ALL) if (entity.getType() == boss) PATCH.wrong(() -> "missed " + entity);
        return found;
    }
}
