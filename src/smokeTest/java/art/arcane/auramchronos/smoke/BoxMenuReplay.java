package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;

import java.util.ArrayList;
import java.util.List;

final class BoxMenuReplay {
    static final boolean ENABLED = Boolean.getBoolean("lab.boxMenu");
    static volatile ChronosLab.Visit collect;
    private record Sample(int step, int tick, long box, long hopper, int visits, boolean menu, int stored, int queued,
                          int taken, ShulkerBoxBlockEntity.AnimationStatus lid, float previous, float progress) {}
    final List<Sample> samples = new ArrayList<>();
    private ShulkerBoxBlockEntity box;
    private Container hopper;
    private int visits, initial, openTicks;

    void install(ServerLevel world, BlockPos address) {
        world.setBlockAndUpdate(address.above(), Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(address, Blocks.SHULKER_BOX.defaultBlockState());
        world.setBlockAndUpdate(address.east(), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.WEST));
        box = (ShulkerBoxBlockEntity) world.getBlockEntity(address);
        hopper = (Container) world.getBlockEntity(address.east());
    }

    void visit(BlockEntity machine) {
        if (machine == box) visits++;
    }

    void change(ServerPlayer player, int phase, String mode, int step) {
        visits = 0;
        if (step == 0) {
            samples.clear();
            initial = player.getInventory().countItem(Items.CARROT);
        }
        if (step == 5 || step == 91) {
            if (!hopper.isEmpty() || !box.isEmpty())
                throw new AssertionError("Uncollected menu batch at " + phase + ": " + samples.get(samples.size() - 1));
            hopper.setItem(0, new ItemStack(Items.CARROT, step == 5 ? 3 : 5));
        }
        if (step == 40 || step == 140) ChronosLab.visit = new ChronosLab.Visit(phase, mode, step, box.getBlockPos());
    }

    void observe(ServerLevel world, ServerPlayer player, int step) {
        var pos = box.getBlockPos();
        if (world.getBlockEntity(pos) != box || world.getBlockEntity(pos.east()) != hopper)
            throw new AssertionError("Replaced menu station");
        if (player.isSpectator()) throw new AssertionError("Spectators cannot move the lid or take items");
        boolean open = player.containerMenu instanceof ShulkerBoxMenu;
        if (open && player.containerMenu.getSlot(0).container != box) throw new AssertionError("Wrong box menu");
        openTicks = open ? openTicks + 1 : 0;
        if (openTicks == 16) collect = ChronosLab.visit;
        samples.add(new Sample(step, world.getServer().getTickCount(), pos.asLong(), pos.east().asLong(), visits, open,
                box.countItem(Items.CARROT), hopper.countItem(Items.CARROT), player.getInventory().countItem(Items.CARROT) - initial,
                box.getAnimationStatus(), box.getProgress(0), box.getProgress(1)));
        if (step > 0 && open != samples.get(step - 1).menu) System.out.println("Chronos box " + samples.get(step));
    }
}
