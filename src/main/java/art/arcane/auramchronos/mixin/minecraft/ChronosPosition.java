package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class ChronosPosition implements Inputs.PositionSource {
    @Unique private Inputs.Changes auramchronos$position;

    @Override public void auramchronos$watchPosition(Interval.Handle handle) {
        if (auramchronos$position == null) auramchronos$position = new Inputs.Changes();
        auramchronos$position.watch(handle);
    }

    @Override public void auramchronos$positionChanged() {
        if (auramchronos$position != null) auramchronos$position.publish();
    }

    @Inject(method = "setPosRaw", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/world/entity/Entity;position:Lnet/minecraft/world/phys/Vec3;"))
    private void auramchronos$move(CallbackInfo info) { auramchronos$positionChanged(); }

    @Inject(method = "setPosRaw", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/minecraft/world/entity/Entity;position:Lnet/minecraft/world/phys/Vec3;"))
    private void auramchronos$range(CallbackInfo info) {
        if (MachineEngine.INSTALLED && (Object) this instanceof ServerPlayer player && player.isAddedToWorld())
            MachineEngine.playerChanged(player, false);
    }

    @Inject(method = "setBoundingBox", at = @At("RETURN"))
    private void auramchronos$bounds(CallbackInfo info) {
        var entity = (Entity) (Object) this;
        if (MachineEngine.INSTALLED && entity.isAddedToWorld()) MachineEngine.entered(entity);
    }

    @Inject(method = {"setRemoved", "setUUID", "setLevel"}, at = @At("HEAD"))
    private void auramchronos$leave(CallbackInfo info) { auramchronos$positionChanged(); }
}
