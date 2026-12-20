package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class EngineReplay {
    private static final BlockPos BASE = new BlockPos(325, 225, 8);
    private final List<String> reference = new ArrayList<>();
    private final List<String> active = new ArrayList<>();
    private BrewingStandBlockEntity stand, interrupted, idle;
    private int turn, bound, nativeCalls, idleVisits;
    private boolean enabled;

    EngineReplay(ServerLevel world) {
        var area = new ChunkPos(BASE);
        world.setChunkForced(area.x, area.z, true);
        world.getChunkAt(BASE);
    }

    public static void visit(BlockEntity machine, boolean body) {
        var trial = ChronosLab.engine();
        if (trial == null) return;
        if (machine == trial.stand) {
            if (body) trial.nativeCalls++;
            else trial.bound++;
        }
        if (machine == trial.idle && !body) trial.idleVisits++;
    }

    private BrewingStandBlockEntity place(ServerLevel world, BlockPos pos, boolean filled) {
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        world.setBlockAndUpdate(pos, Blocks.BREWING_STAND.defaultBlockState());
        var machine = (BrewingStandBlockEntity) world.getBlockEntity(pos);
        if (filled) {
            machine.setItem(0, PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.WATER));
            machine.setItem(3, new ItemStack(Items.NETHER_WART));
            machine.setItem(4, new ItemStack(Items.BLAZE_POWDER));
        }
        return machine;
    }

    void before(ServerLevel world) {
        world.resetEmptyTime();
        if (!world.shouldTickBlocksAt(BASE) || !world.areEntitiesLoaded(ChunkPos.asLong(BASE))) return;
        if (turn == 0) {
            MachineEngine.enable(world, enabled);
            stand = place(world, BASE, true);
            interrupted = place(world, BASE.east(), true);
            idle = place(world, BASE.west(), false);
            bound = nativeCalls = idleVisits = 0;
        }
        turn++;
        if (turn == 101) interrupted.getItem(3).shrink(1);
        if (turn == 150) interrupted.setItem(3, new ItemStack(Items.NETHER_WART));
        if (turn == 200) PotionUtils.setPotion(interrupted.getItem(0), Potions.EMPTY);
        if (turn == 300) idle.setItem(4, new ItemStack(Items.BLAZE_POWDER));
    }

    void after(ServerLevel world) throws IOException {
        if (turn == 0) return;
        if (turn == 1 || turn == 100 || turn == 101 || turn == 150 || turn == 199 || turn == 200
                || turn == 300 || turn == 400 || turn == 401 || turn == 404) {
            var state = turn + ":" + stand.saveWithoutMetadata() + ":" + interrupted.saveWithoutMetadata()
                    + ":" + idle.saveWithoutMetadata() + ":" + world.getBlockState(BASE);
            (enabled ? active : reference).add(state);
        }
        if (turn != 404) return;
        if (PotionUtils.getPotion(stand.getItem(0)) != Potions.AWKWARD) throw new AssertionError("Missing brew: " + stand.saveWithoutMetadata());
        String result = "engine=" + enabled + " bound=" + bound + " body=" + nativeCalls + " idle=" + idleVisits
                + " " + MachineEngine.status(world) + "\n";
        Files.writeString(Path.of("engine-visits.txt"), result, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        if (!enabled) {
            if (bound != 404 || nativeCalls != 404) throw new AssertionError(result);
            enabled = true;
            turn = 0;
            return;
        }
        for (int index = 0; index < reference.size(); index++) {
            if (!reference.get(index).equals(active.get(index))) throw new AssertionError("First differing brew: "
                    + reference.get(index) + " vs " + active.get(index));
        }
        if (bound > 6 || nativeCalls != 1 || idleVisits > 3) throw new AssertionError(result);
        MachineEngine.enable(world, false);
        Files.writeString(Path.of("chronos-pass.txt"), Files.readString(Path.of("engine-visits.txt")));
        world.getServer().halt(false);
    }
}
