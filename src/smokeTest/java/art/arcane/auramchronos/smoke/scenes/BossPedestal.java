package art.arcane.auramchronos.smoke.scenes;

import net.mcreator.terramity.entity.EnchanterMerlinEntity;
import net.mcreator.terramity.init.TerramityModEntities;
import net.mcreator.terramity.procedures.EnchanterMerlinOnEntityTickUpdateProcedure;
import net.mcreator.terramity.procedures.PinkFairyJarOnTickUpdateProcedure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** The dying enchanter remembers the last pedestal in the mod's own order, or none. A fairy jar reaches the player beside it. */
final class BossPedestal implements Scene {
    private EnchanterMerlinEntity merlin;

    @Override public String mod() { return "terramity"; }

    private static Block block(String name) { return BuiltInRegistries.BLOCK.get(new ResourceLocation("terramity", name)); }

    @Override public void build(ServerLevel world, BlockPos middle) {
        merlin = (EnchanterMerlinEntity) (Mob) Scenes.put(world, TerramityModEntities.ENCHANTER_MERLIN.get(), middle);
        merlin.setNoAi(true);
    }

    private String search(ServerLevel world) {
        var data = merlin.getEntityData();
        data.set(EnchanterMerlinEntity.DATA_bothDeath, true);
        data.set(EnchanterMerlinEntity.DATA_pFound, false);
        // The mod counts one up and looks at every twentieth.
        data.set(EnchanterMerlinEntity.DATA_deathTimer, 19);
        EnchanterMerlinOnEntityTickUpdateProcedure.execute(world, merlin.getX(), merlin.getY(), merlin.getZ(), merlin);
        boolean found = data.get(EnchanterMerlinEntity.DATA_pFound);
        var place = new BlockPos(data.get(EnchanterMerlinEntity.DATA_pX), data.get(EnchanterMerlinEntity.DATA_pY), data.get(EnchanterMerlinEntity.DATA_pZ));
        data.set(EnchanterMerlinEntity.DATA_bothDeath, false);
        data.set(EnchanterMerlinEntity.DATA_deathTimer, 0);
        return found ? place.subtract(merlin.blockPosition()).toShortString() : "none";
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < 20) return null;
        var at = merlin.blockPosition();
        var before = search(world);
        var places = new BlockPos[]{at.offset(-4, 5, 3), at.offset(9, 5, -8), at.offset(12, 1, 12)};
        for (var pos : places) world.setBlock(pos, block("offering_pedestal").defaultBlockState(), 2 | 16);
        var after = search(world);
        for (var pos : places) world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
        if (!before.equals("none") || !after.equals("9, 5, -8")) throw new AssertionError("The enchanter saw " + before + " and then " + after);
        // The player watching this scene stands ten blocks up.
        var jar = middle.offset(3, 10, 0);
        world.setBlock(jar, block("pink_fairy_jar").defaultBlockState(), 2 | 16);
        for (int count = 0; count < 4; count++) PinkFairyJarOnTickUpdateProcedure.execute(world, jar.getX(), jar.getY(), jar.getZ());
        world.setBlock(jar, Blocks.AIR.defaultBlockState(), 2 | 16);
        var player = world.getNearestPlayer(jar.getX(), jar.getY(), jar.getZ(), 8, false);
        if (player == null || !player.hasEffect(MobEffects.REGENERATION)) throw new AssertionError("The jar did nothing for " + player);
        return "the enchanter saw " + before + " and then " + after + ", and the jar helped the player";
    }
}
