package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;

/** A golem behind a wall is told about a villager under threat. The mod tells it even though it cannot see the attacker. */
final class VillageDefence implements Scene {
    private Mob golem;
    private Villager villager;
    private Slime attacker;

    @Override public String mod() { return "guardvillagers"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 9);
        for (int z = -8; z <= 8; z++) for (int up = 0; up < 5; up++) world.setBlock(middle.offset(0, up, z), Blocks.STONE.defaultBlockState(), 2);
        golem = Scenes.put(world, EntityType.IRON_GOLEM, middle.offset(4, 0, 0));
        villager = Scenes.put(world, EntityType.VILLAGER, middle.offset(-4, 0, 3));
        // A slime does not go for villagers by itself, so nothing else can set this off.
        attacker = Scenes.put(world, EntityType.SLIME, middle.offset(-4, 0, -3));
        attacker.setSize(1, true);
        attacker.setNoAi(true);
        for (var mob : new Mob[]{golem, villager, attacker}) mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < 60) {
            if (golem.getTarget() != null) golem.setTarget(null);
            return null;
        }
        if (turn == 60) {
            golem.setTarget(null);
            attacker.setTarget(villager);
            if (golem.getTarget() != attacker) throw new AssertionError("The golem was not told about the attacker, it has " + golem.getTarget());
        }
        return "the golem was told about the attacker";
    }
}
