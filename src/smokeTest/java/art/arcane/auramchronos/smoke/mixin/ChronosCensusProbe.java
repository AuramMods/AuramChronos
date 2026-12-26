package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.Census;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Consumer;

/** Times each mob and each machine, for the census. */
@Mixin(Level.class)
abstract class ChronosCensusProbe {
    @WrapMethod(method = "guardEntityTick")
    private <Kind extends Entity> void chronosSmoke$mob(Consumer<Kind> tick, Kind entity, Operation<Void> original) {
        if (!((Object) this instanceof ServerLevel)) {
            original.call(tick, entity);
            return;
        }
        long start = System.nanoTime();
        original.call(tick, entity);
        Census.mob(entity, System.nanoTime() - start);
    }
}

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosCensusMachine {
    @Shadow @Final private BlockEntity blockEntity;
    @WrapMethod(method = "tick")
    private void chronosSmoke$machine(Operation<Void> original) {
        long start = System.nanoTime();
        original.call();
        if (blockEntity.getLevel() instanceof ServerLevel) Census.machine(blockEntity, System.nanoTime() - start);
    }
}
