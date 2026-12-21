package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class EngineBatchReplay {
    final EngineIntakeReplay intake = new EngineIntakeReplay();
    private final List<BlockPos> areas = new ArrayList<>();
    private final List<BlockEntity> group = new ArrayList<>();
    private final List<List<CompoundTag>> reference = new ArrayList<>();
    private int row;

    EngineBatchReplay(ServerLevel world) {
        for (int index = 0; index < 4; index++) {
            var origin = new BlockPos(320 + 16 * (index % 2), 209, 16 * (index / 2));
            areas.add(origin);
            var area = new ChunkPos(origin);
            world.setChunkForced(area.x, area.z, true);
            world.getChunkAt(origin);
        }
    }

    boolean ready(ServerLevel world) {
        for (var pos : areas) if (!world.shouldTickBlocksAt(pos) || !world.areEntitiesLoaded(ChunkPos.asLong(pos))) return false;
        return true;
    }

    void before(ServerLevel world, int turn) {
        intake.before(world, turn, areas);
        if (turn == 1) {
            row = 0;
            group.clear();
            for (var origin : areas) for (int index = 0; index < 64; index++) {
                var pos = origin.offset(index % 8 * 2, 0, index / 8 * 2);
                world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                var block = index < 56 ? Blocks.FURNACE : Blocks.CAMPFIRE;
                world.setBlockAndUpdate(pos, block.defaultBlockState().setValue(BlockStateProperties.LIT, true));
                var machine = world.getBlockEntity(pos);
                if (machine instanceof AbstractFurnaceBlockEntity oven) {
                    oven.setItem(0, new ItemStack(Items.IRON_ORE, 2));
                    var tag = oven.saveWithoutMetadata();
                    tag.putInt("BurnTime", 330);
                    tag.putInt("CookTime", 100);
                    tag.putInt("CookTimeTotal", 200);
                    oven.load(tag);
                } else {
                    var fire = (CampfireBlockEntity) machine;
                    for (int slot = 0; slot < 4; slot++) fire.placeFood(null, new ItemStack(Items.BEEF), 100 + slot * 35);
                }
                group.add(machine);
            }
        }
        if (turn == 100) ((AbstractFurnaceBlockEntity) group.get(0)).setItem(0, ItemStack.EMPTY);
    }

    void after(ServerLevel world, int turn, boolean enabled) throws IOException {
        intake.after(world, turn, enabled);
        if (turn != 50 && turn != 100 && turn != 205 && turn != 300 && turn != 404) return;
        var state = group.stream().map(machine -> machine.saveWithoutMetadata().copy()).toList();
        if (!enabled) reference.add(state);
        else {
            var expected = reference.get(row++);
            for (int index = 0; index < group.size(); index++) if (!state.get(index).equals(expected.get(index)))
                throw new AssertionError("batch member " + index + " at " + turn + ": " + state.get(index) + " vs " + expected.get(index));
        }
        if (turn != 404) return;
        if (!((AbstractFurnaceBlockEntity) group.get(0)).getItem(2).isEmpty()
                || ((AbstractFurnaceBlockEntity) group.get(1)).getItem(2).getCount() != 2) throw new AssertionError("batch products");
        if (enabled) {
            var runtime = Chronos.current(world, Chronos.Site.PRODUCTION);
            runtime.export(Path.of("engine-trace.json"));
            var counts = MachineEngine.status(world);
            if (Integer.getInteger("auramchronos.workers", 4) > 0 && counts.getOrDefault("production.accepted", 0L) == 0)
                throw new AssertionError("no productive spans: " + counts);
        }
    }
}
