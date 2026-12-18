package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.TickOrder;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

@Mixin(Level.class)
abstract class ChronosTickOrder implements MachineDispatch.Order {
    @Shadow @Final protected List<TickingBlockEntity> blockEntityTickers;

    @Override public List<TickingBlockEntity> auramchronos$order() { return blockEntityTickers; }

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", ordinal = 0, remap = false,
            target = "Lcom/google/common/collect/Lists;newArrayList()Ljava/util/ArrayList;"))
    private ArrayList<TickingBlockEntity> auramchronos$install(ArrayList<TickingBlockEntity> initial) {
        return MachineDispatch.SLEEP && (Object) this instanceof ServerLevel && initial.getClass() == ArrayList.class
                && initial.isEmpty() ? new TickOrder<>() : initial;
    }

    @ModifyExpressionValue(method = "tickBlockEntities", at = @At(value = "INVOKE", remap = false,
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<TickingBlockEntity> auramchronos$pass(Iterator<TickingBlockEntity> original) {
        return MachineDispatch.SLEEP && blockEntityTickers instanceof TickOrder<TickingBlockEntity> order
                ? MachineDispatch.pass((Level) (Object) this, order) : original;
    }
}
