package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.BarrelScan;
import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.EngineReplay;
import art.arcane.auramchronos.smoke.HopperContents;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.BooleanSupplier;

@Mixin(HopperBlockEntity.class)
abstract class ChronosContactProbe {
    @Inject(method = "pushItemsTick", at = @At("HEAD"))
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, HopperBlockEntity hopper, CallbackInfo info) {
        EngineReplay.visit(hopper, true);
    }

    @Inject(method = "tryMoveItems", at = @At("RETURN"))
    private static void chronosSmoke$moved(Level world, BlockPos pos, BlockState state, HopperBlockEntity hopper,
                                            BooleanSupplier pull, CallbackInfoReturnable<Boolean> info) {
        if (info.getReturnValueZ()) EngineReplay.effect(hopper, "moved");
    }

    @Inject(method = "getSourceContainer", at = @At("HEAD"))
    private static void chronosSmoke$source(Level world, Hopper source, CallbackInfoReturnable<Container> info) {
        if (source instanceof HopperBlockEntity hopper) EngineReplay.effect(hopper, "source");
    }

    @Shadow protected abstract NonNullList<ItemStack> getItems();

    @WrapOperation(method = "tryMoveItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;isEmpty()Z"))
    private static boolean chronosSmoke$empty(HopperBlockEntity hopper, Operation<Boolean> original) {
        var reads = HopperContents.lookup(hopper);
        if (reads == null) return original.call(hopper);
        if (reads.mode == HopperContents.Mode.NATIVE) return reads.record(original.call(hopper));
        boolean check = reads.mode == HopperContents.Mode.CHECK;
        boolean expected = check && original.call(hopper);
        if (!check) hopper.unpackLootTable(null);
        var slots = ((ChronosContactProbe) (Object) hopper).getItems();
        boolean empty = true;
        for (int slot = 0; slot < slots.size(); slot++) {
            if (!slots.get(slot).isEmpty()) {
                empty = false;
                break;
            }
        }
        if (check && expected != empty) throw new AssertionError("Mismatched hopper contents at " + hopper.getBlockPos());
        return reads.record(empty);
    }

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
