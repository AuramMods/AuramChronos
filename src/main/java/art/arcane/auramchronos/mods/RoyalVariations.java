package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.function.Supplier;

/**
 * Every undead mob and every enderman looks for someone with one certain effect, every other turn. The mod asks each
 * neighbour about teams and owners first and about the effect last, and hardly anyone ever has it.
 */
public final class RoyalVariations {
    private static final Patch PATCH = Patch.named("royalvariations");
    // The mod wants its victim within sixteen blocks.
    private static final double REACH = 16.5;
    public static final MobEffect VICTIM = effect("chosen_victim"), GAZE = effect("pressing_gaze");

    private RoyalVariations() {}

    private static MobEffect effect(String name) { return ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation("royalvariations", name)); }

    public static LivingEntity find(Mob mob, MobEffect effect, Supplier<LivingEntity> original) {
        return effect == null ? original.get() : Rare.find(PATCH, mob, REACH, effect, living -> living.hasEffect(effect), original);
    }
}
