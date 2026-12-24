package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Thermal;
import cofh.lib.util.helpers.MathHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EngineThermalReplay {
    public interface Ticks {
        int chronosSmoke$nativeTicks();
        int chronosSmoke$updates();
    }

    public interface Upgrade { boolean chronosSmoke$install(ItemStack stack); }
    private static final List<String> TYPES = List.of("furnace", "crucible", "bottler", "brewer", "centrifuge", "chiller",
            "crystallizer", "insolator", "press", "pulverizer", "pyrolyzer", "refinery", "sawmill", "smelter");
    private final List<BlockEntity> machines = new ArrayList<>();
    private final EngineThermalMatrix matrix = new EngineThermalMatrix();
    private final EngineThermalLine line = new EngineThermalLine();
    private final List<String> reference = new ArrayList<>();
    private final int[] visits = new int[TYPES.size()];
    private Thermal.Station oven, melt, press;
    private EngineWitness.Counts pressing;
    private IEnergyStorage cable;
    private int bodies, rate, start, resumed;
    private String supply;

    void visit(BlockEntity machine, boolean body) {
        int index = machines.indexOf(machine);
        if (index < 0) return;
        if (body) bodies++;
        else visits[index]++;
    }

    private void place(ServerLevel world, EngineWitness witness) {
        MathHelper.RANDOM.setSeed(37083L);
        machines.clear();
        for (String type : TYPES) {
            var pos = new BlockPos(320 + machines.size(), 232, 3);
            var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("thermal", "machine_" + type));
            world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(pos, block.defaultBlockState());
            if (!(world.getBlockEntity(pos) instanceof Thermal.Station)) throw new AssertionError("Missing " + type);
            machines.add(world.getBlockEntity(pos));
        }
        bodies = start = resumed = 0;
        Arrays.fill(visits, 0);
        oven = (Thermal.Station) machines.get(0);
        melt = (Thermal.Station) machines.get(1);
        press = (Thermal.Station) machines.get(TYPES.indexOf("press"));
        pressing = witness.watch((BlockEntity) press, this, "idle", "blocked packing die", "partial FE stall", "refill", "bricks");
        witness.watch((BlockEntity) oven, this, "FE stall", "simulated and committed refill", "iron ingot");
        witness.watch((BlockEntity) melt, this, "snowballs", "375 mB water");
        matrix.attach(TYPES, machines, witness);
        oven.getSlot(0).setItemStack(new ItemStack(Items.IRON_ORE));
        melt.getSlot(0).setItemStack(new ItemStack(Items.SNOWBALL, 3));
        melt.getEnergyStorage().setEnergyStored(5000);
        cable = machines.get(0).getCapability(ForgeCapabilities.ENERGY, Direction.DOWN).orElseThrow(AssertionError::new);
        rate = oven.auramchronos$rate();
        if (rate <= 0 || cable.receiveEnergy(4 * rate, false) != 4 * rate) throw new AssertionError("initial FE " + rate);
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) place(world, witness);
        matrix.before(turn);
        line.before(world, turn);
        int cost = press.auramchronos$rate();
        if (turn == 12) {
            press.getSlot(0).setItemStack(new ItemStack(Items.BRICK, 4));
            press.getSlot(1).setItemStack(new ItemStack(BuiltInRegistries.ITEM.get(new ResourceLocation("thermal", "press_packing_2x2_die"))));
            press.getSlot(2).setItemStack(new ItemStack(Items.BRICKS, 64));
            press.getEnergyStorage().setEnergyStored(3 * cost + 1);
        }
        if (turn == 102) {
            if (pressing.count("start") != 0 || pressing.count("check") == 0 || press.getEnergyStorage().getStored() != 3 * cost + 1)
                throw new AssertionError("Press ignored blocked output");
            var output = press.getSlot(2);
            if (output.extractItem(0, 64, true).getCount() != 64 || output.getCount() != 64
                    || output.extractItem(0, 64, false).getCount() != 64) throw new AssertionError("Press extraction");
        }
        if (turn == 140) {
            if (pressing.count("start") != 1 || press.auramchronos$active() || press.getEnergyStorage().getStored() != 1
                    || press.getSlot(0).getCount() != 4) throw new AssertionError("Press did not stall on partial FE: " + counts());
            press.getEnergyStorage().setEnergyStored(5000);
        }
        if (turn == 60) {
            if (oven.auramchronos$active() || start == 0 || cable.getEnergyStored() != 0) throw new AssertionError("no energy stall");
            if (cable.receiveEnergy(4 * rate, false) != 4 * rate) throw new AssertionError("resume supply");
            oven.getEnergyStorage().setEnergyStored(cable.getMaxEnergyStored());
        }
        int before = cable.getEnergyStored();
        int offer = cable.receiveEnergy(4 * rate, true);
        if (resumed > 0 && turn == resumed + 3 && offer != 3 * rate) throw new AssertionError("before fourth step " + offer);
        if (before != cable.getEnergyStored()) throw new AssertionError("simulated delivery mutated FE");
        supply = before + ":" + offer;
        if (turn == 84 && cable.receiveEnergy(4 * rate, false) != offer) throw new AssertionError("real FE offer");
    }

    void after(int turn, boolean enabled) {
        matrix.after(turn, enabled);
        line.after(turn, enabled);
        if (start == 0 && oven.auramchronos$active()) start = turn;
        if (turn >= 60 && resumed == 0 && oven.auramchronos$active()) resumed = turn;
        if (resumed > 0 && turn == resumed + 3 && cable.receiveEnergy(4 * rate, true) != 4 * rate)
            throw new AssertionError("after fourth step");
        StringBuilder row = new StringBuilder(supply);
        for (var machine : List.of(oven, melt, press)) {
            row.append(':').append(machine.getScaledProgress(10000)).append(':').append(machine.getEnergyStorage().getStored())
                    .append(':').append(machine.auramchronos$active()).append(':').append(machine.auramchronos$remaining())
                    .append(':').append(machine.getSlot(0).getCount()).append(':').append(((BlockEntity) machine).getBlockState());
        }
        row.append(':').append(oven.getSlot(1).getItemStack()).append(':').append(melt.getTankInv().getTank(0).getAmount())
                .append(':').append(press.getSlot(1).getItemStack()).append(':').append(press.getSlot(2).getItemStack());
        if (turn == 94 || turn == 179) row.append(':').append(machines.get(0).saveWithoutMetadata().getInt("Proc"));
        if (!enabled) reference.add(row.toString());
        else if (EngineReplay.EXACT && !reference.get(turn - 1).contentEquals(row)) throw new AssertionError("Thermal turn " + turn + ": "
                + reference.get(turn - 1) + " vs " + row + counts());
        if (turn != 404) return;
        if (pressing.count("start") != 2 || pressing.count("finish") != 1 || press.getSlot(0).getCount() != 0
                || press.getSlot(1).getCount() != 1 || !press.getSlot(2).getItemStack().is(Items.BRICKS)
                || press.getSlot(2).getCount() != 1 || enabled && pressing.count("check") > 6)
            throw new AssertionError("Press output: " + row + " " + pressing.effects);
        var water = melt.getTankInv().getTank(0).getFluidStack();
        if (resumed == 0 || !oven.getSlot(1).getItemStack().is(Items.IRON_INGOT) || water.getFluid() != Fluids.WATER || water.getAmount() != 375)
            throw new AssertionError("Missing Thermal products " + row + counts());
        if (enabled ? bodies != 0 || Arrays.stream(visits).anyMatch(count -> count < 1 || count > 70)
                : bodies != 404 * TYPES.size() || Arrays.stream(visits).anyMatch(count -> count != 404)) throw new AssertionError(counts());
    }

    String counts() { return " thermal=" + Arrays.toString(visits) + " thermalBodies=" + bodies; }
}
