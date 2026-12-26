package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/** Undead leave a golem's mark alone until it has the effect, and then rush it. */
final class RoyalVictims implements Scene {
    private static final int QUIET = 100;
    private final List<Mob> undead = new ArrayList<>();
    private IronGolem golem;
    static MobEffect effect(String name) { return ForgeRegistries.MOB_EFFECTS.getValue(new ResourceLocation("royalvariations", name)); }

    @Override public String mod() { return "royalvariations"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 8);
        golem = Scenes.put(world, EntityType.IRON_GOLEM, middle);
        golem.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
        for (int count = 0; count < 12; count++) {
            var husk = Scenes.put(world, EntityType.HUSK, middle.offset(count % 6 * 2 - 5, 0, count < 6 ? 5 : -5));
            husk.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
            undead.add(husk);
        }
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        long rushing = undead.stream().filter(mob -> mob.hasEffect(effect("undead_rush"))).count();
        if (turn < QUIET) {
            if (rushing > 0) throw new AssertionError(rushing + " undead rushed without a victim");
            return null;
        }
        if (turn == QUIET) golem.addEffect(new MobEffectInstance(effect("chosen_victim"), 100_000, 0));
        // The mod only looks on every fortieth turn of the victim, and a mob only looks every other turn. Some never match.
        return rushing > 0 ? "undead rushed the marked golem" : null;
    }
}
