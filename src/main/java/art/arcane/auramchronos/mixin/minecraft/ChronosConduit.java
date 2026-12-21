package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Conduits;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ConduitBlockEntity.class)
abstract class ChronosConduit implements Conduits.Source {
    @Shadow private boolean isActive;
    @Shadow @Final private List<BlockPos> effectBlocks;
    @Shadow private long nextAmbientSoundActivation;
    @Shadow private static boolean updateShape(Level world, BlockPos pos, List<BlockPos> frame) { throw new AssertionError(); }
    @Shadow private static void updateHunting(ConduitBlockEntity live, List<BlockPos> frame) { throw new AssertionError(); }
    @Shadow private static void applyEffects(Level world, BlockPos pos, List<BlockPos> frame) { throw new AssertionError(); }
    @Shadow private static void updateDestroyTarget(Level world, BlockPos pos, BlockState state, List<BlockPos> frame,
                                                    ConduitBlockEntity live) { throw new AssertionError(); }
    @Unique private Inputs.Section auramchronos$complete;

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void auramchronos$manual(Level world, BlockPos pos, BlockState state, ConduitBlockEntity live, CallbackInfo info) {
        Inputs.change(live);
        ((ChronosConduit) (Object) live).auramchronos$complete = null;
    }

    public boolean auramchronos$frame() {
        var live = (ConduitBlockEntity) (Object) this;
        var world = (ServerLevel) live.getLevel();
        var pos = live.getBlockPos();
        var stamp = Inputs.Section.sample(world, pos, 2);
        if (stamp != null && stamp.equals(auramchronos$complete) && world.isWaterAt(pos)) return true;
        auramchronos$complete = null;
        boolean active = updateShape(world, pos, effectBlocks);
        if (stamp != null && active && effectBlocks.size() == 42 && auramchronos$staticFrame(world, pos)
                && stamp.equals(Inputs.Section.sample(world, pos, 2))) auramchronos$complete = stamp;
        return active;
    }

    @Unique private boolean auramchronos$staticFrame(Level world, BlockPos center) {
        for (var pos : effectBlocks) {
            var block = world.getBlockState(pos).getBlock();
            if (block != Blocks.PRISMARINE && block != Blocks.DARK_PRISMARINE && block != Blocks.PRISMARINE_BRICKS
                    && block != Blocks.SEA_LANTERN) return false;
        }
        for (var pos : BlockPos.betweenClosed(center.offset(-1, -1, -1), center.offset(1, 1, 1))) {
            if (!pos.equals(center) && world.getBlockState(pos) != Blocks.WATER.defaultBlockState()) return false;
        }
        return true;
    }

    public void auramchronos$activate(boolean active) {
        var live = (ConduitBlockEntity) (Object) this;
        isActive = active;
        updateHunting(live, effectBlocks);
        if (!active) return;
        var world = live.getLevel();
        var pos = live.getBlockPos();
        applyEffects(world, pos, effectBlocks);
        updateDestroyTarget(world, pos, live.getBlockState(), effectBlocks, live);
    }

    public long auramchronos$sound() { return nextAmbientSoundActivation; }
    public void auramchronos$sound(long next) { nextAmbientSoundActivation = next; }
}
