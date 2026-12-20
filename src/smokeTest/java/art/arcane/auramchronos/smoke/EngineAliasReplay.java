package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import com.supermartijn642.entangled.EntangledBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

final class EngineAliasReplay {
    private static final BlockPos BASE = new BlockPos(322, 248, 7);
    private static final BlockPos REMOTE = BASE.east(18);
    private final List<String> reference = new ArrayList<>();
    private EntangledBlockEntity face;
    private HopperBlockEntity hopper;
    private BarrelBlockEntity supply, other, sink;
    private IItemHandler cached;
    private int visits;

    private static BarrelBlockEntity barrel(ServerLevel world, BlockPos pos) {
        if (world.getBlockEntity(pos) instanceof BarrelBlockEntity previous) previous.clearContent();
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState());
        return (BarrelBlockEntity) world.getBlockEntity(pos);
    }

    void visit(BlockEntity machine) { if (machine == hopper) visits++; }
    String counts() { return " alias=" + visits; }

    void before(ServerLevel world, int turn, boolean enabled) {
        var dimension = world.dimension().location();
        if (turn == 1) {
            visits = 0;
            world.setBlockAndUpdate(BASE, Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(BASE.above(), Blocks.AIR.defaultBlockState());
            sink = barrel(world, BASE.east());
            supply = barrel(world, REMOTE);
            other = barrel(world, REMOTE.north(2));
            var block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("entangled", "block"));
            world.setBlockAndUpdate(BASE.above(), block.defaultBlockState());
            face = (EntangledBlockEntity) world.getBlockEntity(BASE.above());
            face.bind(REMOTE, dimension);
            world.setBlockAndUpdate(BASE, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.EAST));
            hopper = (HopperBlockEntity) world.getBlockEntity(BASE);
        }
        if (turn == 20) {
            cached = face.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElseThrow(AssertionError::new);
            if (cached != supply.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.DOWN).orElseThrow(AssertionError::new))
                throw new AssertionError("proxy did not expose source");
            if (!cached.insertItem(0, new ItemStack(Items.IRON_INGOT, 2), true).isEmpty() || !supply.isEmpty())
                throw new AssertionError("simulation changed supply");
        }
        if (turn == 30) {
            var network = MachineEngine.network(world);
            var previous = enabled ? network.group(hopper) : null;
            if (enabled && (previous == null || previous.members().size() != 3 || previous.resources().size() != 2
                    || !previous.equals(network.group(supply)))) throw new AssertionError("alias not waiting: " + previous);
            if (!cached.insertItem(0, new ItemStack(Items.IRON_INGOT, 2), false).isEmpty()) throw new AssertionError("insert");
            if (enabled && network.current(previous)) throw new AssertionError("stale alias after write");
        }
        if (turn == 90) {
            other.setItem(0, new ItemStack(Items.GOLD_INGOT, 3));
            face.bind(other.getBlockPos(), dimension);
            if (enabled && MachineEngine.network(world).group(supply) != null) throw new AssertionError("stale source");
        }
        if (turn == 155) face.unbind();
        if (turn == 160) {
            supply.setItem(0, new ItemStack(Items.IRON_INGOT));
            face.bind(REMOTE, dimension);
        }
        if (turn == 210) {
            if (!supply.isEmpty()) throw new AssertionError("did not drain prior source");
            supply = barrel(world, REMOTE);
            supply.setItem(0, new ItemStack(Items.IRON_INGOT, 2));
        }
        if (turn == 300) {
            var far = REMOTE.east(16000);
            face.bind(far, dimension);
            if (enabled && (!"unloaded".equals(MachineEngine.route(face).rejection()) || world.hasChunkAt(far)))
                throw new AssertionError("loaded missing endpoint");
            face.bind(REMOTE, dimension);
        }
    }

    void after(int turn, boolean enabled) {
        var row = supply.saveWithoutMetadata() + ":" + other.saveWithoutMetadata() + ":" + hopper.saveWithoutMetadata()
                + ":" + sink.saveWithoutMetadata();
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 1).equals(row)) throw new AssertionError("alias at " + turn + ": " + reference.get(turn - 1) + " vs " + row);
        if (turn == 404 && (sink.countItem(Items.IRON_INGOT) != 5 || sink.countItem(Items.GOLD_INGOT) != 3
                || !hopper.isEmpty() || !other.isEmpty() || !supply.isEmpty() || enabled && visits > 35))
            throw new AssertionError("alias conservation " + visits + " " + row);
    }
}
