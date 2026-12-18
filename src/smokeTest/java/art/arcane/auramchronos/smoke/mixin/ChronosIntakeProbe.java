package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosWorkshop;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = VanillaInventoryCodeHooks.class, remap = false)
abstract class ChronosIntakeProbe {
    @WrapMethod(method = "lambda$extractHook$0", remap = false)
    private static Boolean chronosSmoke$pull(Hopper source, Pair<IItemHandler, Object> resolved, Operation<Boolean> original) {
        var pulls = source instanceof HopperBlockEntity hopper ? ChronosWorkshop.pulls(hopper) : null;
        if (pulls == null) return original.call(source, resolved);
        var handler = resolved.getKey();
        boolean paired = handler.getClass() == InvWrapper.class && ((InvWrapper) handler).getInv().getClass() == CompoundContainer.class
                && handler.getSlots() == 54;
        long start = System.nanoTime();
        var result = original.call(source, resolved);
        pulls.record(paired, result, System.nanoTime() - start);
        return result;
    }
}
