package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Transfers;
import art.arcane.auramchronos.api.Inputs;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.BooleanSupplier;

@Mixin(HopperBlockEntity.class)
abstract class ChronosHopper implements Transfers.Fields {
    @Shadow private int cooldownTime;
    @Shadow private long tickedGameTime;
    @Unique private boolean auramchronos$vacant;
    @Shadow private static boolean tryMoveItems(Level level, BlockPos pos, BlockState state, HopperBlockEntity machine,
                                               BooleanSupplier pull) { throw new AssertionError(); }

    @Override public int auramchronos$remaining() { return cooldownTime; }
    @Override public void auramchronos$time(long time) { tickedGameTime = time; }
    @Override public void auramchronos$remaining(int turns) { cooldownTime = turns; }
    @Override public boolean auramchronos$emptyAfterTransfer() {
        var machine = (HopperBlockEntity) (Object) this;
        var world = machine.getLevel();
        boolean previous = auramchronos$vacant;
        auramchronos$vacant = false;
        try {
            boolean moved = tryMoveItems(world, machine.getBlockPos(), machine.getBlockState(), machine,
                    () -> HopperBlockEntity.suckInItems(world, machine));
            return !moved && auramchronos$vacant;
        } finally {
            auramchronos$vacant = previous;
        }
    }

    @Inject(method = {"isOnCooldown", "isOnCustomCooldown"}, at = @At("HEAD"))
    private void auramchronos$read(CallbackInfoReturnable<Boolean> info) { Inputs.observe(this); }

    @Inject(method = "getLastUpdateTime", at = @At("HEAD"), remap = false)
    private void auramchronos$readTime(CallbackInfoReturnable<Long> info) { Inputs.observe(this); }

    @WrapOperation(method = "tryMoveInItem", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;tickedGameTime:J"))
    private static long auramchronos$lastTime(HopperBlockEntity hopper, Operation<Long> original) {
        Inputs.observe(hopper);
        return original.call(hopper);
    }

    @Inject(method = {"setCooldown", "setItem", "setItems"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) { Inputs.change(this); }

    @Inject(method = "removeItem", at = @At("HEAD"))
    private void auramchronos$remove(CallbackInfoReturnable<?> info) { Inputs.change(this); }

    @WrapOperation(method = "suckInItems", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/HopperBlockEntity;getItemsAtAndAbove(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;)Ljava/util/List;"))
    private static List<ItemEntity> auramchronos$pickup(Level world, Hopper source, Operation<List<ItemEntity>> original) {
        var runtime = Chronos.current(world, Chronos.Site.PICKUP);
        if (!(source instanceof HopperBlockEntity hopper)) return original.call(world, source);
        var items = runtime == null ? null : runtime.reads().pickup(world, hopper);
        if (items == null) items = original.call(world, source);
        if (MachineEngine.INSTALLED) ((ChronosHopper) (Object) hopper).auramchronos$vacant = items.isEmpty();
        return items;
    }

    @WrapMethod(method = "pushItemsTick")
    private static void auramchronos$countdown(Level level, BlockPos pos, BlockState state, HopperBlockEntity hopper,
                                        Operation<Void> original) {
        if (MachineEngine.INSTALLED) {
            Inputs.change(hopper);
            original.call(level, pos, state, hopper);
            return;
        }
        var runtime = Chronos.current(level, Chronos.Site.HOPPER);
        if (runtime == null || hopper.getClass() != HopperBlockEntity.class || !state.is(Blocks.HOPPER)) {
            original.call(level, pos, state, hopper);
            return;
        }
        long start = System.nanoTime();
        var fields = (ChronosHopper) (Object) hopper;
        int before = fields.cooldownTime;
        boolean locked = !state.getValue(HopperBlock.ENABLED);
        boolean advanced = (locked || before > 1) && runtime.countdown(hopper, before, locked, level.getGameTime(), delta -> {
            fields.cooldownTime = delta.remaining();
            fields.tickedGameTime = delta.lastTime();
        });
        if (!advanced) original.call(level, pos, state, hopper);
        runtime.record(level, pos, hopper, Chronos.Site.HOPPER, start, System.nanoTime(), 1,
                runtime.recording() ? Integer.toString(before) : null, runtime.recording() ? Integer.toString(fields.cooldownTime) : null,
                advanced ? locked && before <= 0 ? "sleep" : "eager" : before == 1 ? "wake" : "native");
    }
}
