package art.arcane.auramchronos.smoke;

import appeng.blockentity.misc.ChargerBlockEntity;
import appeng.api.config.Actionable;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.blockentity.qnb.QuantumBridgeBlockEntity;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;

final class EngineGridReplay {
    private static final BlockPos CENTER = new BlockPos(328, 196, 7);
    private final ServerLevel nether;
    private final List<String> reference = new ArrayList<>();
    private final List<BlockEntity> bridges = new ArrayList<>();
    private QuantumBridgeBlockEntity near, far;
    private ChargerBlockEntity charger;
    private ItemStack pair;
    private ItemStack cell;
    private IAEItemPowerStorage store;
    private double interrupted;
    private final EngineBusReplay buses;
    private int visits, connected;

    EngineGridReplay(ServerLevel world) {
        nether = world.getServer().getLevel(Level.NETHER);
        var area = new ChunkPos(CENTER);
        nether.setChunkForced(area.x, area.z, true);
        nether.getChunkAt(CENTER);
        buses = new EngineBusReplay(nether, CENTER);
    }

    boolean ready() {
        nether.resetEmptyTime();
        return nether.shouldTickBlocksAt(CENTER) && nether.areEntitiesLoaded(ChunkPos.asLong(CENTER)) && buses.ready();
    }

    void visit(BlockEntity machine) { if (bridges.contains(machine)) visits++; }
    String counts() { return " quantum=" + visits + " connected=" + connected + " charged=" + store.getAECurrentPower(cell) + buses.counts(); }

    private static BlockEntity place(ServerLevel world, BlockPos pos, String id) {
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("ae2", id));
        world.setBlockAndUpdate(pos, block.defaultBlockState());
        return world.getBlockEntity(pos);
    }

    private QuantumBridgeBlockEntity ring(ServerLevel world) {
        if (world.getBlockEntity(CENTER) instanceof QuantumBridgeBlockEntity old) old.getInternalInventory().clear();
        for (var pos : BlockPos.betweenClosed(CENTER.west(2).below(), CENTER.east(2).above()))
            world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        for (var pos : BlockPos.betweenClosed(CENTER.west().below(), CENTER.east().above())) {
            if (!pos.equals(CENTER)) bridges.add(place(world, pos.immutable(), "quantum_ring"));
        }
        var center = (QuantumBridgeBlockEntity) place(world, CENTER, "quantum_link");
        bridges.add(center);
        return center;
    }

    void before(ServerLevel world, int turn, boolean enabled, EngineWitness witness) {
        if (turn == 1) {
            visits = connected = 0;
            bridges.clear();
            buses.clear(world);
            near = ring(world);
            far = ring(nether);
            place(world, CENTER.west(2), "creative_energy_cell");
            charger = (ChargerBlockEntity) place(nether, CENTER.east(2), "charger");
            witness.service(charger, "ae2:charger", "charge", this, "full idle", "item removed", "power loss", "charged cell");
            cell = new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("ae2", "energy_cell")));
            store = (IAEItemPowerStorage) cell.getItem();
            store.injectAEPower(cell, store.getAEMaxPower(cell) - 80000, Actionable.MODULATE);
            buses.place(world, witness);
            pair = new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("ae2", "quantum_entangled_singularity")));
            QuantumBridgeBlockEntity.assignFrequency(pair);
        }
        if (turn == 30) {
            if (!near.isFormed() || !far.isFormed()) throw new AssertionError("unformed quantum bridge");
            near.getInternalInventory().setItemDirect(0, pair.copy());
        }
        if (turn == 30 || turn == 245) far.getInternalInventory().setItemDirect(0, pair.copy());
        if (turn == 111 || turn == 215) charger.getInternalInventory().setItemDirect(0, cell);
        if (turn == 153) {
            interrupted = store.getAECurrentPower(cell);
            if (interrupted <= store.getAEMaxPower(cell) - 80000 || interrupted >= store.getAEMaxPower(cell))
                throw new AssertionError("Charger failed to accrue partial energy: " + interrupted);
            charger.getInternalInventory().setItemDirect(0, ItemStack.EMPTY);
        }
        buses.before(turn, witness);
        if (turn == 170) {
            var network = MachineEngine.network(world);
            var old = enabled ? network.group(near) : null;
            far.getInternalInventory().setItemDirect(0, ItemStack.EMPTY);
            if (enabled && (network.current(old) || network.bridged(near))) throw new AssertionError("stale bridge");
        }
        if (turn == 90 || turn == 205 || turn == 310) {
            var node = charger.getMainNode().getNode();
            var manager = node.getGrid().getTickManager();
            if (!manager.sleepDevice(node)) throw new AssertionError("device did not sleep");
            charger.setInternalCurrentPower(0);
            if (!manager.wakeDevice(node)) throw new AssertionError("device did not wake");
            if (enabled) {
                var network = MachineEngine.network(world);
                var group = network.group(near);
                boolean linked = turn != 205;
                if (group == null || group.rejection() != null || network.bridged(near) != linked
                        || (group.priority() == 256) != linked || network.group(charger).priority() != 256
                        || linked && !group.equals(network.group(charger)))
                    throw new AssertionError("remote demand at " + turn + ": " + group + " vs " + network.group(charger));
            }
        }
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        var first = near.getMainNode().getGrid();
        var second = far.getMainNode().getGrid();
        boolean joined = first != null && first == second;
        if (joined) connected++;
        var row = near.isFormed() + ":" + far.isFormed() + ":" + joined + ":" + near.isPowered() + ":"
                + far.isPowered() + ":" + charger.getInternalCurrentPower() + ":" + store.getAECurrentPower(cell)
                + ":" + charger.getInternalInventory().getStackInSlot(0).isEmpty() + ":" + charger.isWorking();
        if (turn == 235 && store.getAECurrentPower(cell) != interrupted || turn == 404 && store.getAECurrentPower(cell) != store.getAEMaxPower(cell))
            throw new AssertionError("Charging while isolated or incomplete: " + row);
        buses.after(turn, enabled, joined);
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 1).equals(row)) throw new AssertionError("grid at " + turn + ": " + reference.get(turn - 1) + " vs " + row);
        if ((turn == 150 || turn == 235 || turn == 400) && (joined != (turn != 235) || joined != (charger.getInternalCurrentPower() > 0)))
            throw new AssertionError("grid delivery at " + turn + ": " + row);
        if (turn == 404 && (connected < 280 || enabled && (visits >= 18 * 100 || MachineEngine.status(world).get("links.requests") == 0)))
            throw new AssertionError(counts() + " " + MachineEngine.status(world));
    }
}
