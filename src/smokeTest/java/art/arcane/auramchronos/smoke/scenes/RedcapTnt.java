package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import twilightforest.entity.ai.goal.RedcapLightTNTGoal;
import twilightforest.entity.monster.Redcap;
import twilightforest.init.TFEntities;

import java.util.ArrayList;
import java.util.List;

/** A redcap finds no TNT, then the first of several in the mod's own order, also across a chunk edge and below zero. */
final class RedcapTnt implements Scene {
    private Redcap redcap;

    @Override public String mod() { return "twilightforest"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        redcap = (Redcap) (Mob) Scenes.put(world, TFEntities.REDCAP.get(), middle);
        redcap.setNoAi(true);
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < 20) return null;
        var goal = new RedcapLightTNTGoal(redcap, 1);
        var at = redcap.blockPosition();
        var seen = new ArrayList<String>();
        for (var places : List.of(List.<BlockPos>of(), List.of(at.offset(8, 8, 8)), List.of(at.offset(8, 8, 8), at.offset(-7, 2, 5), at.offset(-7, 2, -3), at.offset(1, 0, 1)), List.of(at.offset(9, 0, 0)))) {
            for (var pos : places) world.setBlock(pos, Blocks.TNT.defaultBlockState(), 2 | 16);
            var found = goal.findBlockTNTNearby(8);
            seen.add(found == null ? "none" : found.subtract(at).toShortString());
            for (var pos : places) world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        if (!seen.equals(List.of("none", "8, 8, 8", "-7, 2, -3", "none"))) throw new AssertionError("The redcap saw " + seen);
        // And the goal itself starts and stops with it.
        world.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(true, world.getServer());
        try {
            boolean before = goal.canUse();
            world.setBlock(at.offset(3, 0, 0), Blocks.TNT.defaultBlockState(), 2 | 16);
            boolean after = goal.canUse();
            if (before || !after) throw new AssertionError("The goal said " + before + " without TNT and " + after + " with it");
        } finally {
            world.getGameRules().getRule(GameRules.RULE_MOBGRIEFING).set(false, world.getServer());
            world.setBlock(at.offset(3, 0, 0), Blocks.AIR.defaultBlockState(), 2 | 16);
        }
        return "the redcap saw " + seen;
    }
}
