package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;

/** A Naga skips ahead along its route in a loop, also while a worker is still searching for that route. */
final class NagaCharge implements Scene {
    private Mob naga;
    private Cow cow;
    private double walked;

    @Override public String mod() { return "twilightforest"; }

    @SuppressWarnings("unchecked") @Override public void build(ServerLevel world, BlockPos middle) {
        // It circles its prey at up to 16 blocks before it charges.
        Scenes.pen(world, middle, 19);
        cow = Scenes.put(world, EntityType.COW, middle);
        cow.setNoAi(true);
        cow.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
        naga = Scenes.put(world, (EntityType<Mob>) BuiltInRegistries.ENTITY_TYPE.get(new ResourceLocation("twilightforest", "naga")), middle.offset(-9, 0, 0));
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        naga.setTarget(cow);
        walked += Math.sqrt(naga.distanceToSqr(naga.xo, naga.getY(), naga.zo));
        if (turn == PATIENCE - 1) throw new AssertionError("The naga walked " + Math.round(walked) + " blocks, is " + Math.round(naga.distanceTo(cow)) + " away, after " + naga.getTarget()
                + ", ticked " + naga.tickCount + ", path " + naga.getNavigation().getPath() + ", home " + naga.getRestrictCenter());
        return cow.getLastHurtByMob() == naga ? "the naga rammed the cow" : null;
    }
}
