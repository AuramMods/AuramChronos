package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Hives;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(BeehiveBlockEntity.class)
abstract class ChronosHive implements Hives.Nest {
    @Shadow @Final private List<Hives.Bee> stored;
    @Shadow private BlockPos savedFlowerPos;
    @Shadow private static void tickOccupants(Level world, BlockPos pos, BlockState state, List<Hives.Bee> bees,
                                              BlockPos flower) { throw new AssertionError(); }

    public List<Hives.Bee> auramchronos$bees() { return stored; }
    public void auramchronos$release() {
        var live = (BeehiveBlockEntity) (Object) this;
        tickOccupants(live.getLevel(), live.getBlockPos(), live.getBlockState(), stored, savedFlowerPos);
    }

    @Inject(method = "storeBee", at = @At("HEAD"))
    private void auramchronos$entry(CallbackInfo info) { Inputs.change(this); }
    @Inject(method = "releaseAllOccupants", at = @At("HEAD"))
    private void auramchronos$exit(CallbackInfoReturnable<?> info) { Inputs.change(this); }
    @Inject(method = "writeBees", at = @At("HEAD"))
    private void auramchronos$read(CallbackInfoReturnable<?> info) { Inputs.observe(this); }
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void auramchronos$manual(Level world, BlockPos pos, BlockState state, BeehiveBlockEntity live, CallbackInfo info) {
        Inputs.change(live);
    }
}
