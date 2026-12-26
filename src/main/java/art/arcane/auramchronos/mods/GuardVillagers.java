package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import art.arcane.auramchronos.Searches;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Villagers of three trades can heal or repair. The mod makes every villager go through everyone it can see, several
 * times a turn, and asks about the trade last. Defenders are found by going through every mob around whoever was hit.
 */
public final class GuardVillagers {
    private static final Patch PATCH = Patch.named("guardvillagers");
    private static final EntityType<?> GUARD = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("guardvillagers", "guard"));

    /** What a helping villager needs before it matters who is around. */
    public interface Helper { boolean auramchronos$mayHelp(Villager villager); }

    private GuardVillagers() {}

    public static boolean starts(Helper helper, Villager villager, BooleanSupplier original) {
        if (!PATCH.on()) return original.getAsBoolean();
        if (!PATCH.checking()) return helper.auramchronos$mayHelp(villager) && original.getAsBoolean();
        long start = System.nanoTime();
        boolean may = helper.auramchronos$mayHelp(villager);
        long middle = System.nanoTime();
        boolean starts = original.getAsBoolean();
        PATCH.compare(middle - start, may ? 0 : System.nanoTime() - middle);
        if (starts && !may) PATCH.wrong(() -> villager + " would have helped as " + helper.getClass().getSimpleName());
        return starts;
    }

    /** The mod only ever picks guards and iron golems from this list. Without one nearby there is nothing to go through. */
    public static List<Mob> defenders(Level level, AABB area, Supplier<List<Mob>> original) {
        if (!PATCH.on() || GUARD == null) return original.get();
        boolean nobody = Searches.nobody(level, GUARD, area) && Searches.nobody(level, EntityType.IRON_GOLEM, area);
        return nobody ? List.of() : original.get();
    }
}
