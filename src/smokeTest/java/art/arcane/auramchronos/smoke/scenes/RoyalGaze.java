package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;

/** An enderman ignores a cow until it has the effect. */
final class RoyalGaze implements Scene {
    private static final int QUIET = 100;
    private Mob enderman;
    private Cow cow;

    @Override public String mod() { return "royalvariations"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 8);
        Scenes.roof(world, middle, 8);
        cow = Scenes.put(world, EntityType.COW, middle.offset(3, 0, 0));
        cow.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
        enderman = Scenes.put(world, EntityType.ENDERMAN, middle.offset(-3, 0, 0));
        enderman.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < QUIET) {
            if (enderman.getTarget() == cow) throw new AssertionError("The enderman went for an unmarked cow");
            return null;
        }
        if (turn == QUIET) cow.addEffect(new MobEffectInstance(RoyalVictims.effect("pressing_gaze"), 100_000, 0));
        return enderman.getTarget() == cow ? "the enderman went for the marked cow" : null;
    }
}
