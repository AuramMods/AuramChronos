package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Beacons;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(BeaconBlockEntity.BeaconBeamSection.class)
abstract class ChronosBeamSection implements Beacons.Segment {
    @Shadow protected abstract void increaseHeight();
    public void auramchronos$extend() { increaseHeight(); }
}
