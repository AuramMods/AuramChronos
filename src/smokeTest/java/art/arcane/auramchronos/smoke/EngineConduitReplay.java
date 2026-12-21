package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Conduits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

final class EngineConduitReplay {
    private static final BlockPos CENTER = new BlockPos(327, 152, 7);
    private final List<String> reference = new ArrayList<>();
    private ConduitBlockEntity live;
    private Drowned target;
    private float health;
    private long sound;
    private EngineWitness.Counts visits;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            for (var pos : BlockPos.betweenClosed(CENTER.offset(-2, -2, -2), CENTER.offset(2, 2, 2))) {
                var block = pos.distManhattan(CENTER) == 0 ? Blocks.AIR
                        : pos.distSqr(CENTER) <= 3 ? Blocks.WATER : Blocks.PRISMARINE;
                world.setBlock(pos, block.defaultBlockState(), 18);
            }
            world.setBlock(CENTER.west(), Blocks.STONE.defaultBlockState(), 18);
            world.setBlock(CENTER, Blocks.CONDUIT.defaultBlockState(), 18);
            live = (ConduitBlockEntity) world.getBlockEntity(CENTER);
            visits = witness.watch(live, this, "dry", "frame", "target damage", "broken frame", "drain", "restart", "ambient RNG");
            sound = 0;
        }
        if (turn == 51 || turn == 300) world.setBlock(CENTER.west(), Blocks.WATER.defaultBlockState(), 18);
        if (turn == 70) {
            target = EntityType.DROWNED.create(world);
            target.setNoAi(true);
            target.setNoGravity(true);
            target.setPersistenceRequired();
            target.moveTo(CENTER.getX() + 1.5, CENTER.getY() - 1, CENTER.getZ() + .5);
            if (!world.addFreshEntity(target)) throw new AssertionError("missing conduit target");
            health = target.getHealth();
        }
        if (turn == 80) {
            if (!target.isInWaterOrRain()) target.baseTick();
            var nearby = world.getEntitiesOfClass(LivingEntity.class, new AABB(CENTER).inflate(8));
            if (!target.isInWaterOrRain() || !nearby.contains(target))
                throw new AssertionError("conduit target at " + target.position() + " wet=" + target.isInWaterOrRain()
                        + " ticks=" + target.tickCount + " nearby=" + nearby);
        }
        if (turn == 90) target.discard();
        if (turn == 171) world.setBlock(CENTER.east(2), Blocks.STONE.defaultBlockState(), 18);
        if (turn == 216) world.setBlock(CENTER.east(2), Blocks.PRISMARINE.defaultBlockState(), 18);
        if (turn == 245) world.setBlock(CENTER.west(), Blocks.STONE.defaultBlockState(), 18);
    }

    void after(int turn, boolean enabled) {
        long time = live.getLevel().getGameTime();
        long next = ((Conduits.Source) live).auramchronos$sound();
        boolean due = live.isActive() && time > sound;
        if (due ? next < time + 60 || next > time + 99 : next != sound) throw new AssertionError("ambient time " + turn);
        sound = next;
        if (live.tickCount != turn || turn == 80 && (target.getHealth() >= health || !live.isHunting())
                || turn == 200 && (!live.isActive() || live.isHunting()) || turn == 280 && live.isActive()
                || turn == 320 && !live.isHunting()) throw new AssertionError("conduit turn " + turn + " " + visits.effects
                + " ticks=" + live.tickCount + " hunting=" + live.isHunting() + " data=" + live.saveWithoutMetadata()
                + (target == null ? "" : " health=" + target.getHealth() + "/" + health + " wet=" + target.isInWaterOrRain()));
        String row = live.isActive() + ":" + live.isHunting() + ":" + visits.count("effects") + ":" + visits.count("target")
                + ":" + live.saveWithoutMetadata().hasUUID("Target") + ":" + (turn < 70 || turn >= 90 ? 0 : target.getHealth());
        if (!enabled) reference.add(row);
        else if (!row.equals(reference.get(turn - 1))) throw new AssertionError("conduit " + turn + " " + row + " vs " + reference.get(turn - 1));
        if (turn == 404 && (visits.count("target") != 8 || visits.count("effects") != 8
                || (enabled ? visits.bound > 22 || visits.count("shape") >= 10 : visits.count("shape") != 10)))
            throw new AssertionError(counts() + visits.effects);
    }

    String counts() { return " conduit=" + visits.bound + " frameSearches=" + visits.count("shape"); }
}
