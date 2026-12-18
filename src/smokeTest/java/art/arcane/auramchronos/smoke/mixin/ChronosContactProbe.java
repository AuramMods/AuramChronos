package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.BarrelScan;
import art.arcane.auramchronos.smoke.ChronosWorkshop;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(HopperBlockEntity.class)
abstract class ChronosContactProbe {
    @WrapOperation(method = "ejectItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;isFullContainer(Lnet/minecraft/world/Container;Lnet/minecraft/core/Direction;)Z"))
    private static boolean chronosSmoke$barrel(Container output, Direction side, Operation<Boolean> original,
            Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper) {
        return BarrelScan.check(level, hopper, output, side, original);
    }

    @WrapOperation(method = "entityInside", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/shapes/Shapes;joinIsNotEmpty(Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/VoxelShape;Lnet/minecraft/world/phys/shapes/BooleanOp;)Z"))
    private static boolean chronosSmoke$contact(VoxelShape item, VoxelShape intake, BooleanOp operation,
            Operation<Boolean> original, Level level, BlockPos pos, BlockState state, Entity entity, HopperBlockEntity hopper) {
        var cost = level instanceof ServerLevel world ? ChronosWorkshop.cost(world, hopper) : null;
        if (cost == null) return original.call(item, intake, operation);
        boolean locked = !state.getValue(HopperBlock.ENABLED);
        long start = System.nanoTime();
        boolean hit = original.call(item, intake, operation);
        cost.contact(locked, hit, System.nanoTime() - start);
        return hit;
    }
}
