package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

final class EngineIntakeReplay {
    private final Set<BlockEntity> intakes = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<ItemEntity> items = new ArrayList<>();
    private final List<BlockPos> drops = new ArrayList<>();
    private final List<List<Integer>> reference = new ArrayList<>();
    private int visits, bodies;

    void visit(BlockEntity machine, boolean body) {
        if (machine instanceof HopperBlockEntity && intakes.contains(machine)) {
            if (body) bodies++;
            else visits++;
        }
    }

    void before(ServerLevel world, int turn, List<BlockPos> chunks) {
        if (turn == 1) {
            visits = bodies = 0;
            intakes.clear();
            drops.clear();
            items.clear();
            for (var chunk : chunks) {
                var start = chunk.atY(24);
                for (int index = 0; index < 40; index++) {
                    var pos = start.offset(index % 8 * 2, 0, index / 8 * 2);
                    world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                    intakes.add(place(world, pos));
                }
                var target = start.offset(start.getX() == 320 ? 14 : 0, 0, 6);
                var sink = (BarrelBlockEntity) world.getBlockEntity(target.below());
                sink.clearContent();
                drops.add(target);
                var item = new ItemEntity(world, start.getX() + .5, 27, start.getZ() + 6.5,
                        new ItemStack(Items.BRICK, drops.size()));
                item.setNoGravity(true);
                item.setDeltaMovement(0, 0, 0);
                if (!world.addFreshEntity(item)) throw new AssertionError("Cannot place intake stream");
                items.add(item);
            }
        }
        if (turn <= 96) for (int index = 0; index < items.size(); index++) {
            var start = chunks.get(index);
            items.get(index).setPos(start.getX() + .5 + turn % 15, 27, start.getZ() + 6.5);
        }
        if (turn == 97) for (int index = 0; index < items.size(); index++) {
            var target = drops.get(index ^ 1);
            items.get(index).setPos(target.getX() + .5, 25.25, target.getZ() + .5);
        }
    }

    private static HopperBlockEntity place(ServerLevel world, BlockPos pos) {
        world.setBlock(pos.below(), Blocks.BARREL.defaultBlockState(), 18);
        world.setBlock(pos, Blocks.HOPPER.defaultBlockState(), 18);
        return (HopperBlockEntity) world.getBlockEntity(pos);
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        if (turn >= 95 && turn <= 137) {
            var counts = new ArrayList<Integer>();
            for (var target : drops) {
                var hopper = (HopperBlockEntity) world.getBlockEntity(target);
                var sink = (BarrelBlockEntity) world.getBlockEntity(target.below());
                counts.add(hopper.countItem(Items.BRICK));
                counts.add(sink.countItem(Items.BRICK));
            }
            if (!enabled) reference.add(counts);
            else if (!reference.get(turn - 95).equals(counts))
                throw new AssertionError("cross-chunk intake " + turn + ": " + counts + " vs " + reference.get(turn - 95));
            if (turn == 137 && (!counts.equals(List.of(0, 2, 0, 1, 0, 4, 0, 3)) || items.stream().anyMatch(ItemEntity::isAlive)))
                throw new AssertionError("intake products " + counts);
        }
        if (turn != 404) return;
        var stats = MachineEngine.status(world);
        if (!enabled ? visits != 404 * 160 || bodies != visits : visits > 480 || bodies != 0)
            throw new AssertionError(counts());
        if (enabled && (stats.get("workers") > 0 ? stats.get("area.maskConsumed") < 1 || stats.get("area.maskPruned") < 1000
                : stats.get("area.maskSubmitted") != 0)) throw new AssertionError("intake index " + stats);
    }

    String counts() { return " intakeGrid=" + visits + " intakeBodies=" + bodies; }
}
