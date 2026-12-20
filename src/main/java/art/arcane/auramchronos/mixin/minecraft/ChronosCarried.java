package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.GameEvents;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(Inventory.class)
abstract class ChronosCarried {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/NonNullList;withSize(ILjava/lang/Object;)Lnet/minecraft/core/NonNullList;"))
    private NonNullList<ItemStack> auramchronos$index(NonNullList<ItemStack> original) {
        return MachineEngine.INSTALLED ? new GameEvents.Slots(original) : original;
    }

    @ModifyExpressionValue(method = "tick", at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/player/Inventory;compartments:Ljava/util/List;"))
    private List<NonNullList<ItemStack>> auramchronos$events(List<NonNullList<ItemStack>> groups) {
        var owner = (Inventory) (Object) this;
        if (MachineEngine.INSTALLED && !owner.player.level().isClientSide && Inputs.dispatch(owner.player.level(),
                GameEvents.INVENTORY, new GameEvents.Carried(owner, groups))) return List.of();
        return groups;
    }
}
