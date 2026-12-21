package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Beacons;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity.BeaconBeamSection;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(BeaconBlockEntity.class)
abstract class ChronosBeacon implements Beacons.Beam {
    @Shadow private int lastCheckY;
    @Shadow private List<BeaconBeamSection> checkingBeamSections;
    @Shadow List<BeaconBeamSection> beamSections;
    @Shadow int levels;
    @Shadow MobEffect primaryPower;
    @Shadow MobEffect secondaryPower;
    @Shadow private static int updateBase(Level world, int east, int height, int south) { throw new AssertionError(); }
    @Shadow private static void applyEffects(Level world, BlockPos pos, int size, MobEffect first, MobEffect second) { throw new AssertionError(); }

    public int auramchronos$cursor() { return lastCheckY; }
    public void auramchronos$cursor(int height) { lastCheckY = height; }
    public int auramchronos$levels() { return levels; }
    public List<BeaconBeamSection> auramchronos$begin(boolean reset) {
        if (reset) {
            checkingBeamSections = new ArrayList<>();
            lastCheckY = ((BeaconBlockEntity) (Object) this).getBlockPos().getY() - 1;
        }
        return checkingBeamSections;
    }
    public void auramchronos$power() {
        if (beamSections.isEmpty()) return;
        var live = (BeaconBlockEntity) (Object) this;
        var world = live.getLevel();
        var pos = live.getBlockPos();
        levels = updateBase(world, pos.getX(), pos.getY(), pos.getZ());
        if (levels > 0 && !beamSections.isEmpty()) {
            applyEffects(world, pos, levels, primaryPower, secondaryPower);
            BeaconBlockEntity.playSound(world, pos, SoundEvents.BEACON_AMBIENT);
        }
    }
    public void auramchronos$publish() {
        lastCheckY = ((BeaconBlockEntity) (Object) this).getLevel().getMinBuildHeight() - 1;
        beamSections = checkingBeamSections;
    }
    @Inject(method = "tick", at = @At("HEAD"))
    private static void auramchronos$manual(Level world, BlockPos pos, BlockState state, BeaconBlockEntity live, CallbackInfo info) {
        if (!world.isClientSide) Inputs.change(live);
    }
}
