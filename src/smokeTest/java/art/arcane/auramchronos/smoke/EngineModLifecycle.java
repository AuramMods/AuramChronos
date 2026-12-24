package art.arcane.auramchronos.smoke;

import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.parts.automation.ExportBusPart;
import art.arcane.auramchronos.BusPlans;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Thermal;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

final class EngineModLifecycle {
    // Thermal looks for work every ten turns. This run always switches to workers and then turns Chronos off, however it
    // was started. A machine that was waiting for its answer at that moment starts one round later.
    private static final int LATEST_START = 25;
    private final BlockPos processor, host;
    private BlockEntity original;
    private ExportBusPart bus;
    private int previousEnergy, unloadedEnergy;
    private int previousTicks, previousUpdates;

    EngineModLifecycle(BlockPos processor) {
        this.processor = processor;
        host = processor.south(5);
    }

    private IPartItem<?> part(String id) {
        return (IPartItem<?>) BuiltInRegistries.ITEM.get(new ResourceLocation("ae2", id));
    }

    void place(ServerLevel world) {
        world.setBlockAndUpdate(processor, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(processor, BuiltInRegistries.BLOCK.get(new ResourceLocation("thermal", "machine_centrifuge")).defaultBlockState());
        original = world.getBlockEntity(processor);
        var station = (Thermal.Station) original;
        station.getSlot(0).setItemStack(new ItemStack(Items.ALLIUM, 16));
        station.getEnergyStorage().setEnergyStored(16000);
        previousEnergy = station.getEnergyStorage().getStored();
        world.setBlockAndUpdate(host, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(host.east(), Blocks.BARREL.defaultBlockState());
        world.setBlockAndUpdate(host.west(), BuiltInRegistries.BLOCK.get(new ResourceLocation("ae2", "creative_energy_cell")).defaultBlockState());
        PartHelper.setPart(world, host, null, null, part("fluix_glass_cable"));
        bus = (ExportBusPart) PartHelper.setPart(world, host, Direction.EAST, null, part("export_bus"));
        bus.getConfig().setStack(16, new GenericStack(AEItemKey.of(Items.ALLIUM), 1));
    }

    private ExportBusPart restoredBus(ServerLevel world) {
        var current = (ExportBusPart) PartHelper.getPart(world, host, Direction.EAST);
        if (current == null || !AEItemKey.of(Items.ALLIUM).equals(current.getConfig().getKey(16)))
            throw new AssertionError("Lost export configuration at " + host);
        return current;
    }

    void unloaded() {
        if (!original.isRemoved() || ((MachineEngine.Access) original).auramchronos$interval() != null
                || bus.getMainNode().getNode() != null || ((BusPlans.Part) bus).auramchronos$plans().installed())
            throw new AssertionError("Live factory after unload at " + host);
        unloadedEnergy = ((Thermal.Station) original).getEnergyStorage().getStored();
        if (unloadedEnergy >= previousEnergy) throw new AssertionError("No work before unload");
    }

    void restored(ServerLevel world) {
        var restored = world.getBlockEntity(processor);
        if (restored == original || restoredBus(world) == bus || ((Thermal.Station) restored).getEnergyStorage().getStored() != unloadedEnergy)
            throw new AssertionError("Stale part or unearned FE debit during unload");
    }

    void resumed(ServerLevel world) {
        var station = (Thermal.Station) world.getBlockEntity(processor);
        int delta = unloadedEnergy - station.getEnergyStorage().getStored();
        if (delta <= 0 || delta > 24 * station.auramchronos$rate() || !restoredBus(world).getMainNode().isReady())
            throw new AssertionError("Factory did not resume: FE debit=" + delta);
    }

    void handoff(ServerLevel world, int step) {
        var station = (Thermal.Station) original;
        int stored = station.getEnergyStorage().getStored();
        if (step > 0 && step <= 40 && (previousEnergy - stored != (station.auramchronos$active() ? station.auramchronos$rate() : 0)
                || step > LATEST_START && stored == 16000)) throw new AssertionError("Handoff " + step + ": " + previousEnergy + " -> " + stored);
        previousEnergy = stored;
        var probe = (EngineThermalReplay.Ticks) original;
        if (step > 0 && step <= 40) {
            boolean nativeTurn = step >= 3 && step <= 5 || step >= 10 && step <= 12;
            int ticks = probe.chronosSmoke$nativeTicks() - previousTicks;
            int updates = probe.chronosSmoke$updates() - previousUpdates;
            boolean scheduled = ((MachineEngine.Access) original).auramchronos$interval() != null;
            if (ticks != (nativeTurn ? 1 : 0) || updates > 1 || (nativeTurn ? scheduled || updates != 1 : !scheduled && updates != 1)
                    || world.getBlockEntity(processor) != original || restoredBus(world) != bus)
                throw new AssertionError("Factory handoff at " + step + ": native=" + nativeTurn + ", ticks=" + ticks
                        + ", updates=" + updates + ", scheduled=" + scheduled + ", FE=" + stored);
        }
        previousTicks = probe.chronosSmoke$nativeTicks();
        previousUpdates = probe.chronosSmoke$updates();
    }

    void reloaded(ServerLevel world, long elapsed) {
        var station = (Thermal.Station) original;
        int debit = previousEnergy - station.getEnergyStorage().getStored();
        if (world.getBlockEntity(processor) != original || restoredBus(world) != bus || debit != elapsed * station.auramchronos$rate())
            throw new AssertionError("Factory reload: " + debit + " FE in " + elapsed + " turns");
    }

    void checkpoint(ServerLevel world, CompoundTag tag) {
        restoredBus(world);
        tag.put("centrifuge", world.getBlockEntity(processor).saveWithFullMetadata());
        tag.put("export", world.getBlockEntity(host).saveWithFullMetadata());
    }

    void restarted(ServerLevel world, CompoundTag expected) {
        var station = (Thermal.Station) world.getBlockEntity(processor);
        int remaining = expected.getCompound("centrifuge").getInt("Proc");
        if (station.auramchronos$remaining() != remaining - station.auramchronos$rate()
                || ((BusPlans.Part) restoredBus(world)).auramchronos$plans().installed())
            throw new AssertionError("Native factory restart " + remaining + " -> " + station.auramchronos$remaining());
    }
}
