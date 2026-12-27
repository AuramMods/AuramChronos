package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.unusual.blockfactorysbosses.entity.YetiEntity;
import net.unusual.blockfactorysbosses.init.BlockFactorysBossesModEntities;

/** A player near a Yeti is weakened and cannot be hurt while it smashes the ground, and only then. */
final class YetiEntrance implements Scene {
    private static final int ARRIVES = 20, SMASHES = 40, LATEST = 80, WHILE_SMASHING = 50;
    private YetiEntity yeti;

    @Override public String mod() { return "block_factorys_bosses"; }

    private static Player player(ServerLevel world, BlockPos middle) {
        var player = world.getNearestPlayer(middle.getX(), middle.getY() + 10, middle.getZ(), 6, false);
        if (player == null) throw new AssertionError("Nobody is watching");
        return player;
    }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 8);
        player(world, middle).removeEffect(MobEffects.WEAKNESS);
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        var player = player(world, middle);
        boolean weak = player.hasEffect(MobEffects.WEAKNESS);
        if (turn >= SMASHES) {
            // Its own turn counts the animation down.
            yeti.getEntityData().set(YetiEntity.DATA_groundsmash_animtime, WHILE_SMASHING);
            if (weak) {
                yeti.discard();
                return "weak only while the yeti smashed";
            }
            if (turn > LATEST) throw new AssertionError("The smash did nothing to " + player);
            return null;
        }
        if (weak) throw new AssertionError("Weak in turn " + turn + (yeti == null ? " without a yeti" : " beside a yeti at rest"));
        if (yeti == null && turn >= ARRIVES) yeti = (YetiEntity) Scenes.put(world, BlockFactorysBossesModEntities.YETI.get(), middle);
        if (yeti != null) yeti.setNoAi(true);
        return null;
    }
}
