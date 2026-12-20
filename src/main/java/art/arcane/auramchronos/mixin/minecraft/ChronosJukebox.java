package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Playback;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(JukeboxBlockEntity.class)
abstract class ChronosJukebox implements Playback.Deck {
    @Shadow private long tickCount;
    @Shadow private long recordStartedTick;
    @Shadow private int ticksSinceLastEvent;
    @Shadow private void stopPlaying() { throw new AssertionError(); }
    @Shadow private void spawnMusicParticles(Level level, BlockPos pos) { throw new AssertionError(); }

    @Inject(method = {"startPlaying", "setItem", "setRecordWithoutPlaying", "tick"}, at = @At("HEAD"))
    private void auramchronos$edit(CallbackInfo info) { Inputs.change(this); }

    @Inject(method = "removeItem", at = @At("HEAD"))
    private void auramchronos$eject(CallbackInfoReturnable<?> info) { Inputs.change(this); }

    @Override public Playback.State auramchronos$playback() {
        var live = (JukeboxBlockEntity) (Object) this;
        boolean playing = live.isRecordPlaying();
        long end = playing ? recordStartedTick + ((RecordItem) live.getFirstItem().getItem()).getLengthInTicks() + 20L : 0;
        return new Playback.State(tickCount, end, ticksSinceLastEvent, playing);
    }

    @Override public void auramchronos$advanceMusic(long turns) {
        ticksSinceLastEvent += (int) turns;
        tickCount += turns;
    }

    @Override public void auramchronos$musicEvent(Playback.EffectDue effect) {
        ticksSinceLastEvent++;
        if (effect == Playback.EffectDue.STOP) stopPlaying();
        else {
            ticksSinceLastEvent = 0;
            var live = (JukeboxBlockEntity) (Object) this;
            var world = live.getLevel();
            world.gameEvent(GameEvent.JUKEBOX_PLAY, live.getBlockPos(), GameEvent.Context.of(live.getBlockState()));
            spawnMusicParticles(world, live.getBlockPos());
        }
        tickCount++;
    }
}
