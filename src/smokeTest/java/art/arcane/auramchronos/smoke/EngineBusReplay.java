package art.arcane.auramchronos.smoke;

import appeng.api.config.Actionable;
import appeng.api.config.RedstoneMode;
import appeng.api.config.SchedulingMode;
import appeng.api.config.Settings;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.ImportBusPart;
import art.arcane.auramchronos.BusPlans;
import art.arcane.auramchronos.Thermal;
import cofh.core.util.control.IReconfigurableTile;
import cofh.core.util.control.ITransferControllableTile;
import cofh.lib.api.control.IReconfigurable.SideConfig;
import cofh.lib.common.fluid.ManagedTankInv;
import cofh.lib.common.inventory.ManagedItemInv;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;

import java.util.ArrayList;
import java.util.List;

public final class EngineBusReplay {
    private static final BlockPos SPINNER = new BlockPos(319, 196, 5);
    private static final BlockPos REFINERY = SPINNER.east(4);
    private static final BlockPos BARREL = SPINNER.south().west();
    private static final BlockPos SINK = REFINERY.east(2).south();
    private static final ThreadLocal<Object> active = new ThreadLocal<>();
    private static double busEnergy, chargerEnergy;
    private static final StringBuilder order = new StringBuilder();
    private final ServerLevel nether;
    private final BlockPos center;
    private final List<String> reference = new ArrayList<>();
    private final List<IOBusPart> parts = new ArrayList<>();
    private final AEKey flower = AEItemKey.of(Items.ALLIUM), dye = AEItemKey.of(Items.MAGENTA_DYE);
    private final AEKey sap = fluid("sap"), syrup = fluid("syrup"), water = AEFluidKey.of(Fluids.WATER);
    private final ItemStack marked = new ItemStack(Items.DIAMOND, 13);
    private final AEKey tagged;
    private Thermal.Station spinner, refinery;
    private IEnergyStorage supply;
    private DriveBlockEntity drive;
    private Container barrel, sink;
    private IOBusPart sender, receiver, left, right;
    private int spentAtSplit, spentDuringSplit;
    private long recovered, collected;

    public static Object enter(Object owner) {
        var part = (IOBusPart) owner;
        order.append(part.getHost().getBlockEntity().getBlockPos().asLong()).append(part.getSide()).append(';');
        EngineReplay.service(owner, "attempt");
        return swap(owner);
    }

    public static Object enterCharge(Object owner) {
        EngineReplay.service(owner, "body");
        return swap(owner);
    }

    private static Object swap(Object owner) {
        var prior = active.get();
        active.set(owner);
        return prior;
    }

    public static void leave(Object previous) {
        if (previous == null) active.remove();
        else active.set(previous);
    }

    public static void scan(boolean importing) {
        if (BusPlans.engineOwnedCall()) return;
        if (active.get() instanceof IOBusPart part && importing == (part instanceof ImportBusPart)) EngineReplay.service(part, "body");
    }

    public static void energy(double amount) {
        if (active.get() instanceof IOBusPart) busEnergy += amount;
        else if (active.get() != null) chargerEnergy += amount;
    }

    public static void transaction(IActionSource source, AEKey key, long offered, Actionable mode, long transferred) {
        if (!(active.get() instanceof IOBusPart part) || source.machine().orElse(null) != part) return;
        order.append(mode).append(':').append(key.getId()).append(':').append(offered).append('>').append(transferred).append(';');
        EngineReplay.service(part, mode == Actionable.SIMULATE ? "simulate" : "commit");
        if (transferred == 0) EngineReplay.service(part, "refused");
        else if (transferred < offered) EngineReplay.service(part, "partial");
    }

    EngineBusReplay(ServerLevel nether, BlockPos center) {
        this.nether = nether;
        this.center = center;
        marked.getOrCreateTag().putString("line", "remote");
        tagged = AEItemKey.of(marked);
        var area = new ChunkPos(SPINNER);
        nether.setChunkForced(area.x, area.z, true);
        nether.getChunkAt(SPINNER);
    }

    boolean ready() { return nether.shouldTickBlocksAt(SPINNER) && nether.areEntitiesLoaded(ChunkPos.asLong(SPINNER)); }

    private static AEFluidKey fluid(String id) {
        return AEFluidKey.of(BuiltInRegistries.FLUID.get(new ResourceLocation("thermal", id)));
    }

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("ae2", id)));
    }

    private BlockEntity thermal(BlockPos pos, String id, Direction input, Direction output) {
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("thermal", id));
        nether.setBlockAndUpdate(pos, block.defaultBlockState());
        var owner = nether.getBlockEntity(pos);
        var sides = (IReconfigurableTile) owner;
        sides.clearAllSides();
        sides.setSideConfig(input, SideConfig.SIDE_INPUT);
        sides.setSideConfig(output, SideConfig.SIDE_OUTPUT);
        return owner;
    }

    private void cable(BlockPos pos) {
        if (PartHelper.setPart(nether, pos, null, null, (IPartItem<?>) item("fluix_glass_cable").getItem()) == null)
            throw new AssertionError("Cable at " + pos);
    }

    private IOBusPart bus(BlockPos host, Direction side, boolean importing, AEKey key, EngineWitness witness) {
        var id = importing ? "import_bus" : "export_bus";
        var part = (IOBusPart) PartHelper.setPart(nether, host, side, null, (IPartItem<?>) item(id).getItem());
        if (part == null) throw new AssertionError(id + " at " + host + " " + side);
        parts.add(part);
        part.getConfig().setStack(16, new GenericStack(key, 1));
        String variant = key instanceof AEFluidKey ? "fluid" : "item";
        witness.service(part, "ae2:" + id, (importing ? "filter-types:" : "export-slots:") + variant,
                this, "quantum drive", variant, "sided transfer", "disconnect", "relink");
        return part;
    }

    void clear(ServerLevel world) {
        parts.clear();
        if (drive != null) drive.getInternalInventory().clear();
        world.setBlockAndUpdate(center.east(2), Blocks.AIR.defaultBlockState());
        for (var pos : BlockPos.betweenClosed(SPINNER.west(2).below(), center.west(2)))
            nether.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        busEnergy = chargerEnergy = 0;
        spentAtSplit = spentDuringSplit = 0;
    }

    void place(ServerLevel world, EngineWitness witness) {
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("ae2", "drive"));
        world.setBlockAndUpdate(center.east(2), block.defaultBlockState());
        drive = (DriveBlockEntity) world.getBlockEntity(center.east(2));
        drive.getInternalInventory().setItemDirect(0, item("item_storage_cell_1k"));
        drive.getInternalInventory().setItemDirect(1, item("fluid_storage_cell_1k"));
        spinner = (Thermal.Station) thermal(SPINNER, "machine_centrifuge", Direction.SOUTH, Direction.EAST);
        var cell = thermal(SPINNER.below(), "energy_cell", Direction.DOWN, Direction.UP);
        supply = cell.getCapability(ForgeCapabilities.ENERGY, Direction.DOWN).orElseThrow(AssertionError::new);
        int remaining = 3200;
        while (remaining > 0) {
            int accepted = supply.receiveEnergy(remaining, false);
            if (accepted <= 0) throw new AssertionError("Cell refused " + remaining);
            remaining -= accepted;
        }
        ((ITransferControllableTile) cell).setControl(false, true);
        refinery = (Thermal.Station) thermal(REFINERY, "machine_refinery", Direction.SOUTH, Direction.EAST);
        refinery.getEnergyStorage().setEnergyStored(4000);
        for (int column = 2; column <= 11; column++) cable(center.west(column));
        for (var pos : List.of(SPINNER, REFINERY)) {
            cable(pos.south());
            cable(pos.east().south());
            cable(pos.east());
        }
        cable(BARREL.west());
        sender = bus(SPINNER.south(), Direction.NORTH, false, flower, witness);
        receiver = bus(SPINNER.east(), Direction.WEST, true, dye, witness);
        upgrade(receiver, "speed_card");
        var fluidOut = bus(REFINERY.south(), Direction.NORTH, false, sap, witness);
        upgrade(fluidOut, "speed_card");
        var fluidIn = bus(REFINERY.east(), Direction.WEST, true, water, witness);
        fluidIn.getConfig().setStack(4, new GenericStack(syrup, 1));
        upgrade(fluidIn, "speed_card");
        nether.setBlockAndUpdate(SINK, Blocks.BARREL.defaultBlockState());
        sink = (Container) nether.getBlockEntity(SINK);
        for (int slot = 1; slot < sink.getContainerSize(); slot++) sink.setItem(slot, new ItemStack(Items.STONE, 64));
        sink.setItem(0, new ItemStack(Items.IRON_INGOT, 62));
        upgrade(bus(SINK.west(), Direction.EAST, false, AEItemKey.of(Items.IRON_INGOT), witness), "speed_card");
        left = bus(BARREL.west(), Direction.EAST, true, tagged, witness);
        right = bus(SPINNER.south(), Direction.WEST, true, tagged, witness);
        if (right.getHost() != sender.getHost()) throw new AssertionError("Missing shared multipart host");
        replaceBarrel();
    }

    private void replaceBarrel() {
        nether.setBlockAndUpdate(BARREL, Blocks.AIR.defaultBlockState());
        nether.setBlockAndUpdate(BARREL, Blocks.BARREL.defaultBlockState());
        barrel = (Container) nether.getBlockEntity(BARREL);
        barrel.setItem(0, new ItemStack(Items.DIAMOND, 5));
    }

    private void upgrade(IOBusPart part, String name) {
        if (!part.getUpgrades().addItems(item(name)).isEmpty()) throw new AssertionError("Rejected " + name);
    }

    private void seed(AEKey key, int amount) {
        var inventory = drive.getMainNode().getGrid().getStorageService().getInventory();
        if (inventory.insert(key, amount, Actionable.MODULATE, IActionSource.empty()) != amount)
            throw new AssertionError("Drive rejected " + amount + " " + key + " active=" + drive.getMainNode().isActive());
    }

    void before(int turn, EngineWitness witness) {
        order.setLength(0);
        if (turn == 74) {
            seed(sap, 1000);
            seed(AEItemKey.of(Items.IRON_INGOT), 9);
            barrel.setItem(1, marked.copy());
            upgrade(left, "speed_card");
            upgrade(right, "speed_card");
            seed(AEItemKey.of(Items.APPLE), 1);
            sender.getConfig().setStack(16, new GenericStack(AEItemKey.of(Items.APPLE), 1));
            seed(flower, 1);
        }
        if (turn == 103) {
            if (!spinner.getSlot(0).isEmpty()) throw new AssertionError("Wrong export filter");
            upgrade(sender, "capacity_card");
            sender.getConfig().setStack(16, null);
            sender.getConfig().setStack(25, new GenericStack(flower, 1));
        }
        if (turn == 185) seed(flower, 1);
        if (turn == 215) {
            sink.setItem(1, ItemStack.EMPTY);
            if (!barrel.getItem(1).isEmpty() || barrel.countItem(Items.DIAMOND) != 5) throw new AssertionError("Tagged extraction");
            replaceBarrel();
            barrel.setItem(1, marked.copyWithCount(3));
            var host = right.getHost();
            host.removePartFromSide(Direction.WEST);
            parts.remove(right);
            var previous = right;
            right = bus(SPINNER.south(), Direction.WEST, true, tagged, witness);
            if (previous == right || host.getPart(Direction.NORTH) != sender) throw new AssertionError("Shared bus lifetime");
            upgrade(right, "redstone_card");
            right.getConfigManager().putSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.HIGH_SIGNAL);
        }
        if (turn == 285) right.getConfigManager().putSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.IGNORE);
        if (turn == 340) sender.getConfigManager().putSetting(Settings.SCHEDULING_MODE, SchedulingMode.ROUNDROBIN);
        if (turn == 373) sender.getConfigManager().putSetting(Settings.SCHEDULING_MODE, SchedulingMode.DEFAULT);
    }

    void after(int turn, boolean enabled, boolean joined) {
        var itemCell = drive.getCellInventory(0);
        var fluidCell = drive.getCellInventory(1);
        if (turn >= 74 && (itemCell == null || fluidCell == null)) throw new AssertionError("Uninitialized drive at " + turn);
        var items = itemCell == null ? new KeyCounter() : itemCell.getAvailableStacks();
        var fluids = fluidCell == null ? new KeyCounter() : fluidCell.getAvailableStacks();
        int iron = sink.countItem(Items.IRON_INGOT);
        long remoteIron = items.get(AEItemKey.of(Items.IRON_INGOT));
        if (iron + remoteIron != (turn < 74 ? 62 : 71) || turn >= 169 && turn <= 235 && iron != 64 || turn == 404 && iron != 71)
            throw new AssertionError("Partial export at " + turn + ": " + iron + " local, " + remoteIron + " remote");
        if (turn >= 74 && items.get(AEItemKey.of(Items.APPLE)) != 1) throw new AssertionError("Accepted a refused input at " + turn);
        int spent = 3200 - supply.getEnergyStored() - spinner.getEnergyStorage().getStored();
        int input = spinner.getSlot(0).getCount();
        int local = ((ManagedItemInv) spinner.getItemInv()).getOutputSlots().stream().mapToInt(slot -> slot.getCount()).sum();
        recovered = items.get(dye);
        collected = items.get(tagged);
        var state = new StringBuilder().append(items.get(flower)).append(':').append(input).append(':').append(local).append(':')
                .append(recovered).append(':').append(collected).append(':').append(barrel.countItem(Items.DIAMOND)).append(':')
                .append(spent).append(':').append(spinner.getScaledProgress(10000)).append(':').append(refinery.getScaledProgress(10000))
                .append(':').append(refinery.getEnergyStorage().getStored()).append(':').append(fluids.get(sap)).append(':')
                .append(fluids.get(syrup)).append(':').append(fluids.get(water)).append(':').append(busEnergy).append(':').append(chargerEnergy);
        var tanks = (ManagedTankInv) refinery.getTankInv();
        for (int index = 0; index < tanks.getTanks(); index++) state.append(':').append(tanks.getTank(index).getAmount());
        for (var part : parts) state.append(part.getMainNode().isActive() ? '+' : '-');
        state.append(':').append(iron).append(':').append(order);
        if (!enabled) reference.add(state.toString());
        else if (!reference.get(turn - 1).contentEquals(state)) throw new AssertionError("Factory at " + turn + ": " + reference.get(turn - 1) + " vs " + state);
        long delivered = turn < 74 ? 0 : turn < 185 ? 1 : 2;
        if ((items.get(flower) + input) * 3 + local + recovered != delivered * 3 || spent < 0 || spent > delivered * 1600)
            throw new AssertionError("Unbalanced line at " + turn + ": " + state);
        if (turn == 169) spentAtSplit = spent;
        if (turn == 235) {
            spentDuringSplit = spent;
            if (joined || spent <= spentAtSplit || items.get(flower) != 1 || recovered != 0 || spent > 1600)
                throw new AssertionError("Split line " + spentAtSplit + " -> " + state);
        }
        if (turn == 404 && (spent != 3200 || recovered != 6 || collected != 16 || barrel.countItem(Items.DIAMOND) != 5
                || fluids.get(syrup) != 500 || fluids.get(water) != 500 || fluids.get(sap) != 0
                || refinery.getEnergyStorage().getStored() != 0 || busEnergy <= 0 || chargerEnergy <= 0))
            throw new AssertionError("Incomplete factory: " + state);
    }

    String counts() {
        return " gridDye=" + recovered + " tagged=" + collected + " isolatedFE=" + (spentDuringSplit - spentAtSplit)
                + " busAE=" + busEnergy + " chargerAE=" + chargerEnergy;
    }
}
