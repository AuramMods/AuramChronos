package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.GameEvents;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ButtonBlock.class)
abstract class ChronosButton implements GameEvents.ButtonEffects {
    @Shadow @Final private int ticksToStayPressed;
    @Shadow @Final private boolean arrowsCanPress;
    @Shadow private void updateNeighbours(BlockState state, Level world, BlockPos pos) { throw new AssertionError(); }
    @Shadow protected abstract void playSound(Player player, LevelAccessor world, BlockPos pos, boolean pressed);

    @Inject(method = "checkPressed", at = @At("HEAD"), cancellable = true)
    private void auramchronos$contact(BlockState state, Level world, BlockPos pos, CallbackInfo info) {
        if (MachineEngine.INSTALLED && !world.isClientSide && state.getBlock() == (Object) this
                && Inputs.dispatch(world, GameEvents.button((ButtonBlock) (Object) this),
                new GameEvents.Button(world, pos, state, arrowsCanPress, ticksToStayPressed))) info.cancel();
    }

    @Override public void auramchronos$button(GameEvents.Button event, boolean pressed) {
        event.world.setBlock(event.pos, event.state.setValue(ButtonBlock.POWERED, pressed), 3);
        updateNeighbours(event.state, event.world, event.pos);
        playSound(null, event.world, event.pos, pressed);
        event.world.gameEvent(event.arrow, pressed ? GameEvent.BLOCK_ACTIVATE : GameEvent.BLOCK_DEACTIVATE, event.pos);
    }
}
