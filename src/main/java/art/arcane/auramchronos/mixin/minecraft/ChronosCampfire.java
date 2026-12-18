package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.IdleTickers;
import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.TickOrder;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CampfireBlockEntity.class)
abstract class ChronosCampfire implements IdleTickers.Fire, MachineDispatch.Sleeper {
    @Shadow @Final private int[] cookingProgress;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"))
    private NonNullList<ItemStack> auramchronos$watch(NonNullList<ItemStack> initial, BlockPos pos, BlockState state) {
        return MachineDispatch.ENABLED && ((Object) this).getClass() == CampfireBlockEntity.class && state.is(Blocks.CAMPFIRE)
                ? MachineDispatch.watch(initial) : initial;
    }

    @Override public IdleTickers.State auramchronos$cooldownState() {
        return IdleTickers.cooling(cookingProgress);
    }

    @Override public TickOrder.Wake auramchronos$ticket() {
        return MachineDispatch.cookingTicket((CampfireBlockEntity) (Object) this);
    }
}
