package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Cooking;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Interval;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CampfireBlockEntity.class)
abstract class ChronosCampfire implements Cooking.Heat<Cooking.Hearth> {
    @Shadow @Final private int[] cookingProgress;
    @Shadow @Final private int[] cookingTime;
    @Shadow @Final private NonNullList<ItemStack> items;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"))
    private NonNullList<ItemStack> auramchronos$watch(NonNullList<ItemStack> initial) {
        return MachineEngine.INSTALLED ? MachineEngine.inventory(this, initial) : initial;
    }

    @Inject(method = "placeFood", at = @At("HEAD"))
    private void auramchronos$place(CallbackInfoReturnable<Boolean> info) { MachineEngine.change(this); }

    @Inject(method = {"cookTick", "cooldownTick"}, at = @At("HEAD"))
    private static void auramchronos$extra(Level world, BlockPos pos, BlockState state, CampfireBlockEntity machine,
                                           CallbackInfo info) { MachineEngine.change(machine); }

    @Override public Cooking.Hearth auramchronos$heat() {
        var fire = (CampfireBlockEntity) (Object) this;
        int occupied = 0;
        for (int slot = 0; slot < items.size(); slot++) if (!items.get(slot).isEmpty()) occupied |= 1 << slot;
        return new Cooking.Hearth(fire.getBlockState().getValue(CampfireBlock.LIT), occupied, cookingProgress, cookingTime);
    }

    @Unique private void auramchronos$advance(boolean heating, int turns) {
        for (int slot = 0; slot < items.size(); slot++) {
            if (heating) {
                if (!items.get(slot).isEmpty()) cookingProgress[slot] += turns;
            } else if (cookingProgress[slot] > 0) {
                cookingProgress[slot] = Math.min(cookingTime[slot], Math.max(0, cookingProgress[slot] - 2 * turns));
            }
        }
    }

    @Unique private void auramchronos$signal() {
        var fire = (CampfireBlockEntity) (Object) this;
        var world = fire.getLevel();
        world.blockEntityChanged(fire.getBlockPos());
        world.updateNeighbourForOutputSignal(fire.getBlockPos(), fire.getBlockState().getBlock());
    }

    @Override public Interval auramchronos$cook(Cooking.Run run) {
        var fire = (CampfireBlockEntity) (Object) this;
        if (run.phase() == Cooking.Phase.IDLE) return Interval.Rest.UNTIL_INPUT;
        if (run.phase() == Cooking.Phase.CALLBACK) {
            CampfireBlockEntity.cookTick(fire.getLevel(), fire.getBlockPos(), fire.getBlockState(), fire);
            return Interval.Rest.NEXT_TURN;
        }
        boolean heating = run.phase() == Cooking.Phase.HEATING;
        long revision = art.arcane.auramchronos.api.Inputs.revision(fire);
        auramchronos$advance(heating, 1);
        auramchronos$signal();
        if (revision != art.arcane.auramchronos.api.Inputs.revision(fire)) return Interval.Rest.NEXT_TURN;
        return auramchronos$heat().until(run.deadline(), cookingProgress);
    }

    @Override public void auramchronos$listen(Interval.Handle handle) {
        var fire = (CampfireBlockEntity) (Object) this;
        boolean lit = fire.getBlockState().getValue(CampfireBlock.LIT);
        boolean active = false;
        for (int slot = 0; slot < items.size(); slot++) {
            MachineEngine.watch(items.get(slot), handle);
            active |= lit ? !items.get(slot).isEmpty() : cookingProgress[slot] > 0;
        }
        if (active) handle.eachTurn(this::auramchronos$signal);
    }
}
