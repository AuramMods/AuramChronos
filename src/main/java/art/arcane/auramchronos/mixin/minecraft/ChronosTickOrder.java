package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.TickOrder;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

@Mixin(Level.class)
abstract class ChronosTickOrder implements MachineDispatch.Order {
    @Shadow @Final @Mutable protected List<TickingBlockEntity> blockEntityTickers;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$engine(CallbackInfo info) {
        if (MachineEngine.INSTALLED && (Object) this instanceof ServerLevel world)
            blockEntityTickers = new MachineEngine(world, blockEntityTickers);
    }

    @Override public List<TickingBlockEntity> auramchronos$order() { return blockEntityTickers; }

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", ordinal = 0, remap = false,
            target = "Lcom/google/common/collect/Lists;newArrayList()Ljava/util/ArrayList;"))
    private ArrayList<TickingBlockEntity> auramchronos$install(ArrayList<TickingBlockEntity> initial) {
        return (MachineDispatch.SLEEP || MachineDispatch.RANGE) && (Object) this instanceof ServerLevel && initial.getClass() == ArrayList.class
                && initial.isEmpty() ? new TickOrder<>() : initial;
    }

    @ModifyExpressionValue(method = "tickBlockEntities", at = @At(value = "INVOKE", remap = false,
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<TickingBlockEntity> auramchronos$pass(Iterator<TickingBlockEntity> original) {
        if (blockEntityTickers instanceof MachineEngine engine) return engine.begin();
        return (MachineDispatch.SLEEP || MachineDispatch.RANGE) && blockEntityTickers instanceof TickOrder<TickingBlockEntity> order
                ? MachineDispatch.pass((Level) (Object) this, order) : original;
    }

    @ModifyExpressionValue(method = "tickBlockEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;shouldTickBlocksAt(Lnet/minecraft/core/BlockPos;)Z"), require = 0)
    private boolean auramchronos$range(boolean allowed, @Local Iterator<?> iterator, @Local TickingBlockEntity entry) {
        if (MachineDispatch.RANGE && !allowed) {
            if (iterator instanceof TickOrder.Cursor<?> cursor) cursor.denied(entry);
            else if (MachineDispatch.RUNS && blockEntityTickers instanceof TickOrder<TickingBlockEntity> order)
                MachineDispatch.deniedOnNativePass((Level) (Object) this, order, entry);
        }
        return allowed;
    }
}
