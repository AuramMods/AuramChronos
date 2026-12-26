package art.arcane.auramchronos.smoke.scenes;

import com.klikli_dev.occultism.api.common.data.GlobalBlockPos;
import com.klikli_dev.occultism.api.common.data.MachineReference;
import com.klikli_dev.occultism.api.common.data.WorkAreaSize;
import com.klikli_dev.occultism.common.blockentity.StableWormholeBlockEntity;
import com.klikli_dev.occultism.common.entity.ai.goal.ManageMachineGoal;
import com.klikli_dev.occultism.common.entity.job.ManageMachineJob;
import com.klikli_dev.occultism.common.entity.spirit.SpiritEntity;
import com.klikli_dev.occultism.registry.OccultismEntities;
import com.klikli_dev.occultism.registry.OccultismMemoryTypes;
import com.klikli_dev.occultism.registry.OccultismSpiritJobs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;

/** A lumberjack finds the tree in its area, and a spirit at a machine the nearest of two ways to its storage. */
final class SpiritWork implements Scene {
    private SpiritEntity lumberjack, worker;
    private BlockPos trunk;

    @Override public String mod() { return "occultism"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        trunk = middle.offset(-9, 0, 6);
        world.setBlock(trunk.below(), Blocks.DIRT.defaultBlockState(), 2);
        for (int up = 0; up < 5; up++) world.setBlock(trunk.above(up), Blocks.OAK_LOG.defaultBlockState(), 2);
        for (var pos : BlockPos.betweenClosed(trunk.offset(-2, 3, -2), trunk.offset(2, 5, 2))) if (world.getBlockState(pos).isAir())
            world.setBlock(pos, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, false).setValue(LeavesBlock.DISTANCE, 1), 2);
        // A log that is no tree.
        world.setBlock(middle.offset(3, 0, 3), Blocks.OAK_LOG.defaultBlockState(), 2);
        lumberjack = (SpiritEntity) (Mob) Scenes.put(world, OccultismEntities.FOLIOT.get(), middle);
        lumberjack.setWorkAreaPosition(middle);
        lumberjack.setWorkAreaSize(WorkAreaSize.MEDIUM);
        lumberjack.setJob(OccultismSpiritJobs.LUMBERJACK.get().create(lumberjack));
        worker = (SpiritEntity) (Mob) Scenes.put(world, OccultismEntities.DJINNI.get(), middle.offset(0, 0, -4));
        worker.setNoAi(true);
        worker.setWorkAreaSize(WorkAreaSize.LARGE);
    }

    private String storage(ServerLevel world, BlockPos middle) throws ReflectiveOperationException {
        var job = new ManageMachineJob(worker);
        var furnace = middle.offset(0, 0, -6);
        world.setBlock(furnace, Blocks.FURNACE.defaultBlockState(), 2);
        // A job forgets a storage that is not there.
        var store = middle.offset(10, 0, 9);
        world.setBlock(store, BuiltInRegistries.BLOCK.get(new ResourceLocation("occultism", "storage_controller")).defaultBlockState(), 2 | 16);
        var controller = new GlobalBlockPos(store, world);
        job.setStorageControllerPosition(controller);
        job.setManagedMachine(MachineReference.from(world.getBlockEntity(furnace), world.getBlockEntity(furnace)));
        var search = ManageMachineGoal.class.getDeclaredMethod("findClosestStorageProxy");
        search.setAccessible(true);
        if (search.invoke(new ManageMachineGoal(worker, job)) != world.getBlockEntity(store)) throw new AssertionError("The spirit did not find the storage itself");
        var link = StableWormholeBlockEntity.class.getDeclaredField("linkedStorageControllerPosition");
        link.setAccessible(true);
        // Two that lead there, one that leads elsewhere and is nearer.
        var places = new BlockPos[]{middle.offset(12, 3, -10), middle.offset(-6, 0, -8), middle.offset(1, 0, -6)};
        for (int place = 0; place < places.length; place++) {
            world.setBlock(places[place], BuiltInRegistries.BLOCK.get(new ResourceLocation("occultism", "stable_wormhole")).defaultBlockState(), 2 | 16);
            link.set(world.getBlockEntity(places[place]), place == 2 ? new GlobalBlockPos(middle, world) : controller);
        }
        var found = (BlockEntity) search.invoke(new ManageMachineGoal(worker, job));
        if (found == null || !found.getBlockPos().equals(places[1])) throw new AssertionError("The spirit chose " + found);
        return "the nearer way to storage";
    }

    private String way;

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) throws Exception {
        if (turn == 20) way = storage(world, middle);
        var tree = lumberjack.getBrain().getMemory(OccultismMemoryTypes.NEAREST_TREE.get()).orElse(null);
        if (tree != null && !tree.equals(trunk)) throw new AssertionError("The lumberjack went for " + tree + " and not " + trunk);
        boolean felled = !world.getBlockState(trunk).is(Blocks.OAK_LOG);
        return turn > 20 && (tree != null || felled) ? "the lumberjack found its tree and the worker " + way : null;
    }
}
