package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Beacons;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class EngineBeaconReplay {
    private static final BlockPos BASE = new BlockPos(341, 293, 13);
    private final List<String> reference = new ArrayList<>();
    private BeaconBlockEntity live;
    private EngineWitness.Counts visits;

    void effect(Level world, BlockPos pos, String name) {
        if (live != null && live.getLevel() == world && BASE.equals(pos)) EngineReplay.effect(live, name);
    }

    void query(ServerLevel world, int east, int south) {
        if (live != null && live.getLevel() == world && east == BASE.getX() && south == BASE.getZ())
            EngineReplay.effect(live, "height");
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            for (var pos : BlockPos.betweenClosed(BASE.offset(-1, -1, -1), BASE.offset(1, -1, 1)))
                world.setBlock(pos, Blocks.IRON_BLOCK.defaultBlockState(), 18);
            world.setBlock(BASE, Blocks.AIR.defaultBlockState(), 18);
            world.setBlock(BASE, Blocks.BEACON.defaultBlockState(), 18);
            live = (BeaconBlockEntity) world.getBlockEntity(BASE);
            var data = new CompoundTag();
            data.putInt("Primary", MobEffect.getId(MobEffects.MOVEMENT_SPEED));
            live.load(data);
            var cases = new ArrayList<>(List.of("sky", "dyes", "obstruct on pulse", "base removal", "rebuild", "tall column"));
            if (ModList.get().isLoaded("quark")) cases.add("Quark redirect");
            visits = witness.watch(live, this, cases.toArray(String[]::new));
        }
        if (turn == 88) world.setBlock(BASE.above(2), Blocks.RED_STAINED_GLASS.defaultBlockState(), 18);
        if (turn == 102) world.setBlock(BASE.above(4), Blocks.BLUE_STAINED_GLASS.defaultBlockState(), 18);
        if (turn == 160) world.setBlock(BASE.above(3), Blocks.IRON_BLOCK.defaultBlockState(), 18);
        if (turn == 184) world.setBlock(BASE.above(3), Blocks.AIR.defaultBlockState(), 18);
        if (turn == 225) world.setBlock(BASE.below().east(), Blocks.AIR.defaultBlockState(), 18);
        if (turn == 265) world.setBlock(BASE.below().east(), Blocks.IRON_BLOCK.defaultBlockState(), 18);
        if (turn == 281) world.setBlock(BASE.above(21), Blocks.GLASS.defaultBlockState(), 18);
        if (turn == 295) world.setBlock(BASE.above(21), Blocks.AIR.defaultBlockState(), 18);
        if (turn == 327) {
            world.setBlock(BASE.above(2), Blocks.AIR.defaultBlockState(), 18);
            world.setBlock(BASE.above(4), Blocks.AIR.defaultBlockState(), 18);
        }
        if (turn == 332 && ModList.get().isLoaded("quark")) {
            var cluster = BuiltInRegistries.BLOCK.get(new ResourceLocation("quark", "red_corundum_cluster")).defaultBlockState();
            world.setBlock(BASE.above(2).west(), Blocks.STONE.defaultBlockState(), 18);
            world.setBlock(BASE.above().east(2), Blocks.STONE.defaultBlockState(), 18);
            world.setBlock(BASE.above(2), cluster.setValue(BlockStateProperties.FACING, Direction.EAST), 18);
            world.setBlock(BASE.above(2).east(2), cluster.setValue(BlockStateProperties.FACING, Direction.UP), 18);
        }
        if (turn == 337) world.setBlock(BASE.above(2), Blocks.AIR.defaultBlockState(), 18);
    }

    void after(int turn, boolean enabled) {
        var sections = live.getBeamSections();
        boolean redirected = live.getPersistentData().getBoolean("quark:redirected");
        if (turn == 80 && sections.isEmpty() || turn == 102 && sections.size() < 2 || turn == 160 && !sections.isEmpty()
                || turn == 240 && !sections.isEmpty() || turn == 332 && ModList.get().isLoaded("quark") && !redirected)
            throw new AssertionError("beam at " + turn + " " + sections + " " + visits.effects);
        String row = live.saveWithoutMetadata().getInt("Levels") + ":" + ((Beacons.Beam) live).auramchronos$cursor() + ":"
                + redirected + ":" + sections.stream().map(section -> section.getClass().getName() + ":" + section.getHeight()
                + Arrays.toString(section.getColor())).toList() + ":" + visits.count("effects") + ":" + visits.count("sounds");
        if (!enabled) reference.add(row);
        else if (!row.equals(reference.get(turn - 1))) throw new AssertionError("beam " + turn + " " + row + " vs " + reference.get(turn - 1));
        if (turn == 404 && (visits.count("effects") != 4 || visits.count("base") != 5
                || (enabled ? visits.bound > 50 || visits.count("height") > 140 : visits.count("height") < 404)))
            throw new AssertionError(counts() + visits.effects);
    }

    String counts() { return " beacon=" + visits.bound + " beamHeights=" + visits.count("height"); }
}
