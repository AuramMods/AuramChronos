package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Vibrations;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.level.gameevent.vibrations.VibrationInfo;
import net.minecraft.world.level.gameevent.vibrations.VibrationSelector;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

@Mixin(VibrationSelector.class)
abstract class ChronosCandidate implements Vibrations.Selector {
    @Shadow private Optional<Pair<VibrationInfo, Long>> currentVibrationData;
    @Unique private Inputs.Changes auramchronos$changes;

    public Long auramchronos$candidateTime() { return currentVibrationData.isEmpty() ? null : currentVibrationData.get().getRight(); }
    public Inputs.Changes auramchronos$changes() {
        if (auramchronos$changes == null) auramchronos$changes = new Inputs.Changes();
        return auramchronos$changes;
    }

    @Inject(method = {"addCandidate", "startOver"}, at = @At("HEAD"))
    private void auramchronos$select(CallbackInfo info) {
        if (auramchronos$changes != null) auramchronos$changes.publish();
    }
}

@Mixin(VibrationSystem.Data.class)
abstract class ChronosFlight implements Vibrations.Flight {
    @Shadow private int travelTimeInTicks;
    @Unique private Inputs.Changes auramchronos$changes;

    public void auramchronos$advance() { travelTimeInTicks--; }
    public Inputs.Changes auramchronos$changes() {
        if (auramchronos$changes == null) auramchronos$changes = new Inputs.Changes();
        return auramchronos$changes;
    }

    @Inject(method = {"setCurrentVibration", "setTravelTimeInTicks", "decrementTravelTime", "setReloadVibrationParticle"}, at = @At("HEAD"))
    private void auramchronos$flight(CallbackInfo info) {
        if (auramchronos$changes != null) auramchronos$changes.publish();
    }
}
