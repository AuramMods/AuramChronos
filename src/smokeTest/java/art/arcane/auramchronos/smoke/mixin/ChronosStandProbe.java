package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BrewingStandBlockEntity.class)
abstract class ChronosStandProbe {
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, BrewingStandBlockEntity stand, CallbackInfo info) {
        ChronosWorkshop.entered(stand);
        EngineReplay.visit(stand, true);
    }

    @Inject(method = "doBrew", at = @At("HEAD"))
    private static void chronosSmoke$callback(Level world, BlockPos pos, NonNullList<ItemStack> items, CallbackInfo info) {
        EngineReplay.effect(world.getBlockEntity(pos), "brew");
    }
}
