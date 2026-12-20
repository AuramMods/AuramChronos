package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.CampfireWindow;
import art.arcane.auramchronos.smoke.ChronosWorkshop;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CampfireBlockEntity.class)
abstract class ChronosCampfireProbe {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"))
    private NonNullList<ItemStack> chronosSmoke$watch(NonNullList<ItemStack> items, BlockPos pos, BlockState state) {
        return CampfireWindow.watch(items, pos);
    }

    @Inject(method = {"cookTick", "cooldownTick"}, at = @At("HEAD"), require = 2)
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, CampfireBlockEntity fire, CallbackInfo info) {
        ChronosWorkshop.entered(fire);
        art.arcane.auramchronos.smoke.EngineReplay.visit(fire, true);
    }
}
