package art.arcane.auramchronos.patch.ars_nouveau;

import art.arcane.auramchronos.mods.ArsNouveau;
import com.hollingsworth.arsnouveau.common.entity.Starbuncle;
import com.hollingsworth.arsnouveau.common.entity.Whirlisprig;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.stream.Stream;

@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.entity.statemachine.starbuncle.HarvestBerryState", remap = false)
abstract class Helpers {
    @WrapMethod(method = "getNearbyManaBerry", remap = false)
    private static BlockPos auramchronos$berry(Level level, Starbuncle starbuncle, Operation<BlockPos> original) {
        return ArsNouveau.berry(level, starbuncle.blockPosition(), () -> original.call(level, starbuncle));
    }
}

@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.entity.goal.whirlisprig.InspectPlantGoal", remap = false)
abstract class Gardeners {
    @Shadow(remap = false) Whirlisprig entity;

    @WrapOperation(method = "m_8056_", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/core/BlockPos;betweenClosedStream(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Ljava/util/stream/Stream;"))
    private Stream<BlockPos> auramchronos$plants(BlockPos from, BlockPos to, Operation<Stream<BlockPos>> original) {
        return ArsNouveau.plants(entity.level(), from, to, () -> original.call(from, to));
    }
}

@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.entity.goal.whirlisprig.BonemealGoal", remap = false)
abstract class Growers {
    @WrapOperation(method = "m_8056_", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/core/BlockPos;betweenClosedStream(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Ljava/util/stream/Stream;"))
    private Stream<BlockPos> auramchronos$grass(BlockPos from, BlockPos to, Operation<Stream<BlockPos>> original, @Local Level world) {
        return ArsNouveau.grass(world, from, to, () -> original.call(from, to));
    }
}

@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.api.util.SourceUtil", remap = false)
abstract class Jars {
    @WrapOperation(method = "canTakeSource", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/core/BlockPos;withinManhattanStream(Lnet/minecraft/core/BlockPos;III)Ljava/util/stream/Stream;"))
    private static Stream<BlockPos> auramchronos$jars(BlockPos center, int x, int y, int z, Operation<Stream<BlockPos>> original, @Local(argsOnly = true) Level level) {
        return ArsNouveau.jars(level, center, x, y, z, () -> original.call(center, x, y, z));
    }
}
