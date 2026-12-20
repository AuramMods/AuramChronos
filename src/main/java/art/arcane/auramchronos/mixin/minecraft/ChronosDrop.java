package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.GameEvents;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class ChronosDrop implements GameEvents.Drop {
    @Shadow private int pickupDelay;
    @Shadow private int age;

    @Override public int auramchronos$delay() { return pickupDelay; }
    @Override public void auramchronos$mergeClocks(int age, int delay) {
        this.age = age;
        pickupDelay = delay;
    }

    @Inject(method = "merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/ItemEntity;merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V"), cancellable = true)
    private static void auramchronos$combine(ItemEntity receiver, ItemStack held, ItemEntity donor, ItemStack offered, CallbackInfo info) {
        if (MachineEngine.INSTALLED && Inputs.dispatch(receiver.level(), GameEvents.MERGE,
                new GameEvents.Pair(receiver, held, donor, offered))) info.cancel();
    }
}
