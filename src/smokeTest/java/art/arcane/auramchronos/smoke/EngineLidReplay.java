package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.common.util.FakePlayerFactory;

import java.util.ArrayList;
import java.util.List;

final class EngineLidReplay {
    private static final BlockPos LIGHT = new BlockPos(331, 309, 6);
    private record Box(ShulkerBoxBlockEntity live, EngineWitness.Counts counts) {}
    private final List<Box> boxes = new ArrayList<>();
    private final List<String> reference = new ArrayList<>();
    private EngineWitness.Counts detector;
    private ArmorStand contact;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            boxes.clear();
            add(world, null, witness);
            for (var color : DyeColor.values()) add(world, color, witness);
            world.setBlockAndUpdate(LIGHT, Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(LIGHT, Blocks.DAYLIGHT_DETECTOR.defaultBlockState());
            detector = witness.watch(world.getBlockEntity(LIGHT), this, "day", "night", "invert", "signal");
            var pos = boxes.get(0).live.getBlockPos();
            contact = new ArmorStand(world, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5);
            contact.setNoGravity(true);
            if (!world.addFreshEntity(contact)) throw new AssertionError("Missing lid contact");
        }
        if (turn == 3 || turn == 80 || turn == 88) boxes.forEach(box -> box.live.triggerEvent(1, 1));
        if (turn == 33 || turn == 85 || turn == 112) boxes.forEach(box -> box.live.triggerEvent(1, 0));
        if (turn == 15) contact.discard();
        if (turn == 195) world.setDayTime(18000);
        if (turn == 115 || turn == 260) {
            var hit = new BlockHitResult(LIGHT.getCenter(), Direction.UP, LIGHT, false);
            var result = world.getBlockState(LIGHT).use(world, FakePlayerFactory.getMinecraft(world), InteractionHand.MAIN_HAND, hit);
            if (!result.consumesAction()) throw new AssertionError("Detector did not invert");
        }
    }

    private void add(ServerLevel world, DyeColor color, EngineWitness witness) {
        int index = boxes.size();
        var pos = new BlockPos(322 + 4 * (index % 7), 130, 3 + 4 * (index / 7));
        world.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(pos, ShulkerBoxBlock.getBlockByColor(color).defaultBlockState().setValue(ShulkerBoxBlock.FACING, Direction.UP));
        var live = (ShulkerBoxBlockEntity) world.getBlockEntity(pos);
        boxes.add(new Box(live, witness.watch(live, this, "open", "close", "reverse", "sweep", "neighbors")));
    }

    void after(ServerLevel world, int turn, boolean enabled) {
        var light = world.getBlockState(LIGHT);
        var first = boxes.get(0);
        var live = first.live;
        var row = light + ":" + detector.count("signal") + ":" + live.getAnimationStatus() + ":" + live.getProgress(0)
                + ":" + live.getProgress(1) + ":" + contact.getY() + ":" + first.counts.effects;
        if (!enabled) reference.add(row);
        else if (!reference.get(turn - 1).equals(row))
            throw new AssertionError("Lid/light " + turn + ": " + reference.get(turn - 1) + " vs " + row);
        if (turn == 12 && contact.getY() <= live.getBlockPos().getY() + 1.4
                || light.getValue(DaylightDetectorBlock.INVERTED) != (turn >= 115 && turn < 260)) throw new AssertionError(row);
        if (turn == 12 || turn == 39 || turn == 91 || turn == 404) for (var box : boxes) {
            if (box.live.getAnimationStatus() != live.getAnimationStatus() || box.live.getProgress(0) != live.getProgress(0)
                    || box.live.getProgress(1) != live.getProgress(1) || !box.counts.effects.equals(first.counts.effects))
                throw new AssertionError("Lid mismatch at " + turn + ": " + box.live.getBlockState());
            if (turn == 404 && (box.counts.count("neighbors") != 10 || box.counts.count("sweep") < 23
                    || (enabled ? box.counts.bound > 16 : box.counts.bound != 404)))
                throw new AssertionError(counts() + " " + box.counts.effects);
        }
        if (turn == 404 && (detector.count("signal") != 22 || (enabled ? detector.bound > 30 : detector.bound != 404)))
            throw new AssertionError(counts() + " " + detector.effects);
    }

    String counts() {
        return " lid=" + boxes.stream().mapToInt(box -> box.counts.bound).sum() + " daylight=" + detector.bound;
    }
}
