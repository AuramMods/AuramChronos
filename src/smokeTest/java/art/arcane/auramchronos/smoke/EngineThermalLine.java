package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Thermal;
import cofh.core.util.control.IReconfigurableTile;
import cofh.lib.api.control.IReconfigurable.SideConfig;
import cofh.lib.common.inventory.ManagedItemInv;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.List;

final class EngineThermalLine {
    private static final BlockPos AUTO = new BlockPos(335, 236, 9);
    private final List<Thermal.Station> batch = new ArrayList<>();
    private final List<String> baseline = new ArrayList<>();
    private Container source, destination;
    private Thermal.Station conveyor;

    private Thermal.Station place(ServerLevel world, BlockPos pos, int flowers) {
        var block = BuiltInRegistries.BLOCK.get(new ResourceLocation("thermal", "machine_centrifuge"));
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos, block.defaultBlockState());
        var station = (Thermal.Station) world.getBlockEntity(pos);
        station.getEnergyStorage().setEnergyStored(3200);
        if (flowers > 0) station.getSlot(0).setItemStack(new ItemStack(Items.ALLIUM, flowers));
        return station;
    }

    private Container barrel(ServerLevel world, BlockPos pos) {
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        return (Container) world.getBlockEntity(pos);
    }

    void before(ServerLevel world, int turn) {
        if (turn == 1) {
            batch.clear();
            for (int area = 0; area < 4; area++) {
                var origin = new BlockPos(320 + area % 2 * 16, 268, area / 2 * 16);
                for (int index = 0; index < 64; index++) batch.add(place(world, origin.offset(index % 8 * 2, 0, index / 8 * 2), 2));
            }
            source = barrel(world, AUTO.west());
            destination = barrel(world, AUTO.east());
            conveyor = place(world, AUTO, 0);
            var sides = (IReconfigurableTile) conveyor;
            sides.clearAllSides();
            sides.setSideConfig(Direction.WEST, SideConfig.SIDE_INPUT);
            sides.setSideConfig(Direction.EAST, SideConfig.SIDE_OUTPUT);
        }
        if (turn == 17) conveyor.transferControl().setControl(true, true);
        if (turn == 43) source.setItem(0, new ItemStack(Items.ALLIUM, 2));
        if (turn == 67) {
            var retired = (BlockEntity) batch.get(0);
            var replacement = place(world, retired.getBlockPos(), 1);
            if (!retired.isRemoved() || retired == replacement) throw new AssertionError("Centrifuge lifetime");
            batch.set(0, replacement);
        }
        if (turn == 350) conveyor.transferControl().setControl(false, false);
    }

    private int dye(Thermal.Station station) {
        return ((ManagedItemInv) station.getItemInv()).getOutputSlots().stream()
                .filter(slot -> slot.getItemStack().is(Items.MAGENTA_DYE)).mapToInt(slot -> slot.getCount()).sum();
    }

    void after(int turn, boolean enabled) {
        var state = new StringBuilder().append(source.countItem(Items.ALLIUM)).append(':').append(destination.countItem(Items.MAGENTA_DYE))
                .append(':').append(conveyor.getSlot(0).getCount()).append(':').append(dye(conveyor)).append(':').append(conveyor.getEnergyStorage().getStored());
        if (turn == 55 || turn == 117 || turn == 210 || turn == 404) {
            int index = 0;
            for (var station : batch) {
                int stored = station.getEnergyStorage().getStored();
                int output = dye(station);
                state.append('|').append(stored).append(':').append(station.auramchronos$remaining()).append(':').append(output);
                if (turn == 404 && (output != (index == 0 ? 3 : 6) || stored != (index == 0 ? 1600 : 0) || !station.getSlot(0).isEmpty()))
                    throw new AssertionError("Centrifuge " + index + " produced " + output + " with " + stored + " FE remaining");
                index++;
            }
        }
        if (!enabled) baseline.add(state.toString());
        else if (EngineReplay.EXACT && !baseline.get(turn - 1).contentEquals(state))
            throw new AssertionError("Concurrent Thermal turn " + turn + ": " + baseline.get(turn - 1) + " vs " + state);
        if (turn == 404 && (!source.isEmpty() || destination.countItem(Items.MAGENTA_DYE) != 6 || conveyor.getEnergyStorage().getStored() != 0))
            throw new AssertionError("Thermal auto-transfer: " + state.substring(0, state.indexOf("|")));
    }
}
