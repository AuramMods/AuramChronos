package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.ChronosLab.Stage;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Mixin(ServerLevel.class)
abstract class ChronosLevelProbe {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerChunkCache;tick(Ljava/util/function/BooleanSupplier;Z)V"))
    private void chronosSmoke$chunks(ServerChunkCache cache, BooleanSupplier time, boolean ticking, Operation<Void> original) {
        ChronosLab.measure((ServerLevel) (Object) this, Stage.CHUNKS, original, cache, time, ticking);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/entity/EntityTickList;forEach(Ljava/util/function/Consumer;)V"))
    private void chronosSmoke$entities(EntityTickList list, Consumer<Entity> consumer, Operation<Void> original) {
        ChronosLab.measure((ServerLevel) (Object) this, Stage.ENTITIES, original, list, consumer);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;tickBlockEntities()V"))
    private void chronosSmoke$machines(ServerLevel world, Operation<Void> original) {
        var replay = ChronosLab.engine();
        if (replay != null) replay.editor(world, true);
        try {
            ChronosLab.measure(world, Stage.MACHINES, original, world);
        } finally {
            if (replay != null) replay.editor(world, false);
        }
    }
}
