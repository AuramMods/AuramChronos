package art.arcane.auramchronos.patch.occultism;

import art.arcane.auramchronos.mods.Occultism;
import com.klikli_dev.occultism.common.entity.spirit.SpiritEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.stream.Stream;

@Pseudo
@Mixin(targets = "com.klikli_dev.occultism.common.entity.ai.goal.ManageMachineGoal", remap = false)
abstract class Spirits {
    @Shadow(remap = false) @Final protected SpiritEntity entity;

    @WrapOperation(method = "findClosestStorageProxy", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/core/BlockPos;betweenClosedStream(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Ljava/util/stream/Stream;"))
    private Stream<BlockPos> auramchronos$machines(BlockPos from, BlockPos to, Operation<Stream<BlockPos>> original) {
        return Occultism.machines(entity.level(), from, to, () -> original.call(from, to));
    }
}

@Pseudo
@Mixin(targets = "com.klikli_dev.occultism.common.entity.ai.sensor.NearestTreeSensor", remap = false)
abstract class Lumberjacks {
    @WrapOperation(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lcom/klikli_dev/occultism/common/entity/spirit/SpiritEntity;)V", remap = false,
            at = @At(value = "INVOKE", remap = true, target = "Lnet/minecraft/core/BlockPos;betweenClosedStream(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Ljava/util/stream/Stream;"))
    private Stream<BlockPos> auramchronos$logs(BlockPos from, BlockPos to, Operation<Stream<BlockPos>> original, @Local(argsOnly = true) ServerLevel world) {
        return Occultism.logs(world, from, to, () -> original.call(from, to));
    }
}
