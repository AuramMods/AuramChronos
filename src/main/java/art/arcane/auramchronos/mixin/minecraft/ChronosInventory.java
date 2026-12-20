package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Transfers;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(RandomizableContainerBlockEntity.class)
abstract class ChronosInventory implements Transfers.Inventory {
    @Shadow protected ResourceLocation lootTable;
    @Shadow protected abstract NonNullList<ItemStack> getItems();

    @Override public List<ItemStack> auramchronos$slots() { return lootTable == null ? getItems() : null; }

    @Inject(method = {"setLootTable(Lnet/minecraft/resources/ResourceLocation;J)V", "setItem", "clearContent"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) { Inputs.change(this); }

    @Inject(method = {"removeItemNoUpdate", "removeItem"}, at = @At("HEAD"))
    private void auramchronos$remove(CallbackInfoReturnable<ItemStack> info) { Inputs.change(this); }
}
