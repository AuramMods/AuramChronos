package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.registries.ForgeRegistries;

/** A player is unaffected while the plot is empty, then becomes invulnerable when a Yeti arrives mid-scene. */
final class BossesRiseCinematic implements Scene {
    private static final int ARRIVAL = 40;
    private Mob boss;

    @Override public String mod() { return "block_factorys_bosses"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 8);
        var player = world.getNearestPlayer(middle.getX(), middle.getY() + 10, middle.getZ(), 4, false);
        if (player == null) throw new AssertionError("No scene player");
        player.removeEffect(MobEffects.DAMAGE_RESISTANCE);
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        var player = world.getNearestPlayer(middle.getX(), middle.getY() + 10, middle.getZ(), 4, false);
        if (player == null) throw new AssertionError("Scene player left");
        boolean protected_ = player.hasEffect(MobEffects.DAMAGE_RESISTANCE);
        if (turn < ARRIVAL) {
            if (protected_) throw new AssertionError("Player became invulnerable with no boss nearby");
            return null;
        }
        if (turn == ARRIVAL) {
            var type = ForgeRegistries.ENTITY_TYPES.getValue(new ResourceLocation("block_factorys_bosses", "yeti"));
            if (type == null || !(type.create(world) instanceof Mob mob)) throw new AssertionError("Bosses' Rises Yeti is unavailable");
            boss = mob;
            boss.moveTo(middle.getX() + 3.0, middle.getY(), middle.getZ(), 0, 0);
            boss.setNoAi(true);
            boss.setPersistenceRequired();
            if (!world.addFreshEntity(boss)) throw new AssertionError("Could not spawn the cinematic Yeti");
            return null;
        }
        if (!protected_) return null;
        return "the player stayed vulnerable until the Yeti arrived, then became invulnerable";
    }
}
