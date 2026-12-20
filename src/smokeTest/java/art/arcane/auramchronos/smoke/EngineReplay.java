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
    private final EngineLidReplay lids = new EngineLidReplay();
    private final List<String> reference = new ArrayList<>();
    private final List<String> active = new ArrayList<>();
    private final EngineCookingReplay cooking = new EngineCookingReplay();
    private final EnginePlaybackReplay playback = new EnginePlaybackReplay();
    private final EngineTransientReplay transients = new EngineTransientReplay();
    private final EnginePistonReplay piston = new EnginePistonReplay();
    private final EngineSkullReplay skulls = new EngineSkullReplay();
    private final EngineWitness witness = new EngineWitness();
    private final EngineTransferReplay transfers = new EngineTransferReplay();
    private final EngineEventReplay events = new EngineEventReplay();
    private final EngineThermalReplay thermal = net.minecraftforge.fml.ModList.get().isLoaded("thermal_expansion") ? new EngineThermalReplay() : null;
    private final EngineKitchenReplay kitchen = net.minecraftforge.fml.ModList.get().isLoaded("farmersdelight") ? new EngineKitchenReplay() : null;
    private final EngineAliasReplay alias = net.minecraftforge.fml.ModList.get().isLoaded("entangled") ? new EngineAliasReplay() : null;
    private final EngineGridReplay grid;
    private final EngineBatchReplay batches;
    private final EngineEntityReplay entities = new EngineEntityReplay();
    private BrewingStandBlockEntity stand, interrupted, idle;
    private boolean started;
    private int turn, bound, nativeCalls, idleVisits;
    private boolean enabled;

    EngineReplay(ServerLevel world) {
        batches = new EngineBatchReplay(world);
        grid = net.minecraftforge.fml.ModList.get().isLoaded("ae2") ? new EngineGridReplay(world) : null;
        var area = new ChunkPos(BASE);
        world.setChunkForced(area.x, area.z, true);
        world.setChunkForced(area.x + 1, area.z, true);
        world.getChunkAt(BASE);
        world.getChunkAt(EngineTransferReplay.EDGE.east());
    }

    public static void music(BlockEntity machine, boolean pulse) {
        var trial = ChronosLab.engine();
        if (trial != null) trial.playback.event(machine, pulse);
        effect(machine, pulse ? "pulse" : "stop");
    }

    public static void bellSearch(BlockPos pos) {
        var trial = ChronosLab.engine();
        if (trial != null) trial.transients.search(pos, trial.witness);
    }

    public static void effect(BlockEntity machine, String name) {
        var trial = ChronosLab.engine();
        if (trial != null) trial.witness.effect(machine, name);
    }

    public static void visit(BlockEntity machine, boolean body) {
        var trial = ChronosLab.engine();
        if (trial == null) return;
        trial.witness.visit(machine, body);
        trial.cooking.visit(machine, body);
        trial.playback.visit(machine, body);
        trial.transfers.visit(machine, body);
        if (trial.thermal != null) trial.thermal.visit(machine, body);
        if (trial.kitchen != null) trial.kitchen.visit(machine, body);
        if (trial.alias != null && !body) trial.alias.visit(machine);
        if (trial.grid != null && !body) trial.grid.visit(machine);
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
        started = false;
        world.resetEmptyTime();
        if (grid != null && !grid.ready()) return;
        if (!world.shouldTickBlocksAt(BASE) || !world.areEntitiesLoaded(ChunkPos.asLong(BASE))) return;
        var adjacent = EngineTransferReplay.EDGE.east();
        if (!world.shouldTickBlocksAt(adjacent) || !world.areEntitiesLoaded(ChunkPos.asLong(adjacent))) return;
        if (turn == 0) {
            if (!batches.ready(world)) return;
            if (world.getGameTime() % 40 != 0) return;
            MachineEngine.enable(world, enabled);
            witness.begin(enabled);
            world.setDayTime(6000);
            world.setWeatherParameters(10000, 0, false, false);
            stand = place(world, BASE, true);
            interrupted = place(world, BASE.east(), true);
            idle = place(world, BASE.west(), false);
            bound = nativeCalls = idleVisits = 0;
        }
        started = true;
        turn++;
        batches.before(world, turn);
        NoTicker.before(world, turn, enabled);
        cooking.before(world, turn);
        playback.before(world, turn, witness);
        transients.before(world, turn, witness);
        piston.before(world, turn, witness);
        skulls.before(world, turn, witness);
        transfers.before(world, turn);
        events.before(world, turn, enabled);
        if (thermal != null) thermal.before(world, turn);
        if (kitchen != null) kitchen.before(world, turn);
        if (alias != null) alias.before(world, turn, enabled);
        if (grid != null) grid.before(world, turn, enabled);
        lids.before(world, turn, witness);
        if (turn == 101) interrupted.getItem(3).shrink(1);
        if (turn == 150) interrupted.setItem(3, new ItemStack(Items.NETHER_WART));
        if (turn == 200) PotionUtils.setPotion(interrupted.getItem(0), Potions.EMPTY);
        if (turn == 300) idle.setItem(4, new ItemStack(Items.BLAZE_POWDER));
    }

    void levelTick(ServerLevel world) {
        if (started && world == world.getServer().overworld()) entities.before(world, turn, enabled);
    }

    public void editor(ServerLevel world, boolean present) {
        if (started) transients.editor(world, present);
    }

    void after(ServerLevel world) throws IOException {
        if (!started) return;
        batches.after(world, turn, enabled);
        cooking.after(turn, enabled);
        playback.after(turn, enabled);
        transients.after(turn, enabled);
        piston.after(world, turn, enabled);
        skulls.after(world, turn);
        transfers.after(world, turn, enabled);
        events.after(world, turn, enabled);
        if (thermal != null) thermal.after(turn, enabled);
        if (kitchen != null) kitchen.after(turn, enabled);
        if (alias != null) alias.after(turn, enabled);
        if (grid != null) grid.after(world, turn, enabled);
        lids.after(world, turn, enabled);
        if (turn == 1 || turn == 100 || turn == 101 || turn == 150 || turn == 199 || turn == 200
                || turn == 300 || turn == 400 || turn == 401 || turn == 404) {
            var state = turn + ":" + stand.saveWithoutMetadata() + ":" + interrupted.saveWithoutMetadata()
                    + ":" + idle.saveWithoutMetadata() + ":" + world.getBlockState(BASE);
            (enabled ? active : reference).add(state);
        }
        if (turn != 404) return;
        if (PotionUtils.getPotion(stand.getItem(0)) != Potions.AWKWARD) throw new AssertionError("Missing brew: " + stand.saveWithoutMetadata());
        String result = "engine=" + enabled + " bound=" + bound + " body=" + nativeCalls + " idle=" + idleVisits
                + lids.counts() + cooking.counts() + transfers.counts() + playback.counts() + transients.counts()
                + (thermal == null ? "" : thermal.counts()) + (kitchen == null ? "" : kitchen.counts())
                + (alias == null ? "" : alias.counts())
                + (grid == null ? "" : grid.counts())
                + " " + MachineEngine.status(world) + "\n";
        witness.end();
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
        EngineInventory.capture(world);
        witness.write();
        ChronosLab.checkpointEngine(world);
    }
}
