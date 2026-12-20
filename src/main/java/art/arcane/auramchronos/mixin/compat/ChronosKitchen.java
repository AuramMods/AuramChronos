package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.Cooking;
import art.arcane.auramchronos.Kitchen;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.RecipeWrapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;
import vectorwing.farmersdelight.common.block.entity.StoveBlockEntity;
import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;

import java.util.Optional;

@Pseudo
@Mixin(targets = {"vectorwing.farmersdelight.common.block.CookingPotBlock", "vectorwing.farmersdelight.common.block.SkilletBlock",
        "vectorwing.farmersdelight.common.block.StoveBlock"}, remap = false)
abstract class ChronosKitchenTicker {
    @Inject(method = "m_142354_", at = @At("RETURN"), cancellable = true)
    private <Live extends BlockEntity> void auramchronos$bind(CallbackInfoReturnable<BlockEntityTicker<Live>> callback) {
        if (MachineEngine.INSTALLED && callback.getReturnValue() != null)
            callback.setReturnValue(Inputs.adapt(callback.getReturnValue()));
    }
}

@Pseudo
@Mixin(targets = "vectorwing.farmersdelight.common.block.entity.SyncedBlockEntity", remap = false)
abstract class ChronosKitchenUpdates implements Kitchen.Updates {
    @Shadow protected abstract void inventoryChanged();
    @Override public void auramchronos$send() { inventoryChanged(); }

    @Inject(method = "inventoryChanged", at = @At("HEAD"))
    private void auramchronos$edit(CallbackInfo info) { Inputs.change(this); }
}

@Pseudo
@Mixin(targets = {"vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity",
        "vectorwing.farmersdelight.common.block.entity.SkilletBlockEntity",
        "vectorwing.farmersdelight.common.block.entity.StoveBlockEntity"}, remap = false)
abstract class ChronosKitchen {
    @Inject(method = "cookingTick", at = @At("HEAD"))
    private static void auramchronos$extra(Level world, BlockPos pos, BlockState state, @Coerce BlockEntity owner,
                                           CallbackInfo info) { Inputs.change(owner); }

    @Inject(method = "m_142466_", at = @At("HEAD"))
    private void auramchronos$load(CallbackInfo info) { Inputs.change(this); }

    @Inject(method = "m_183515_", at = @At("HEAD"))
    private void auramchronos$save(CallbackInfo info) { Inputs.observe(this); }
}

@Pseudo
@Mixin(targets = "vectorwing.farmersdelight.common.block.entity.StoveBlockEntity$1", remap = false)
abstract class ChronosStoveSlots extends ItemStackHandler {
    @Shadow @Final private StoveBlockEntity this$0;
    @Override protected void onContentsChanged(int slot) { Inputs.change(this$0); }
}

@Pseudo
@Mixin(targets = "vectorwing.farmersdelight.common.block.entity.StoveBlockEntity", remap = false)
abstract class ChronosStove implements Cooking.Heat<Kitchen.Plate> {
    @Shadow @Final private ItemStackHandler inventory;
    @Shadow @Final private int[] cookingTimes;
    @Shadow @Final private int[] cookingTimesTotal;
    @Shadow public abstract boolean isStoveBlockedAbove();
    @Shadow private void cookAndOutputItems() { throw new AssertionError(); }

    @Inject(method = "addItem", at = @At("HEAD"))
    private void auramchronos$add(CallbackInfoReturnable<Boolean> info) { Inputs.change(this); }

    @Override public Kitchen.Plate auramchronos$heat() {
        int occupied = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
            if (!inventory.getStackInSlot(slot).isEmpty()) occupied |= 1 << slot;
        boolean lit = ((BlockEntity) (Object) this).getBlockState().getValue(BlockStateProperties.LIT);
        return new Kitchen.Plate(isStoveBlockedAbove(), lit, occupied, cookingTimes, cookingTimesTotal);
    }

    @Override public Interval auramchronos$cook(Cooking.Run run) {
        if (run.phase() == Cooking.Phase.BLOCKED) return Kitchen.spill((BlockEntity) (Object) this, inventory);
        if (run.phase() == Cooking.Phase.IDLE) return Interval.Rest.UNTIL_INPUT;
        if (run.phase() == Cooking.Phase.CALLBACK) {
            cookAndOutputItems();
            return Interval.Rest.NEXT_TURN;
        }
        boolean heating = run.phase() == Cooking.Phase.HEATING;
        int occupied = 0;
        for (int slot = 0; slot < inventory.getSlots(); slot++)
            if (!inventory.getStackInSlot(slot).isEmpty()) occupied |= 1 << slot;
        int mask = occupied;
        auramchronos$advance(heating, mask, 1);
        return new Cooking.Hearth(heating, mask, cookingTimes, cookingTimesTotal).until(run.deadline(), cookingTimes);
    }

    @Unique private void auramchronos$advance(boolean heating, int mask, int turns) {
        for (int slot = 0; slot < cookingTimes.length; slot++) {
            if (!heating) cookingTimes[slot] = Kitchen.cool(cookingTimes[slot], cookingTimesTotal[slot], turns);
            else if ((mask & 1 << slot) != 0) cookingTimes[slot] += turns;
        }
    }

    @Override public void auramchronos$listen(Interval.Handle handle) {
        Kitchen.listen((BlockEntity) (Object) this, inventory, handle, true);
    }
}

@Pseudo
@Mixin(targets = "vectorwing.farmersdelight.common.block.entity.SkilletBlockEntity", remap = false)
abstract class ChronosSkillet implements Cooking.Heat<Kitchen.Plate> {
    @Shadow @Final private ItemStackHandler inventory;
    @Shadow private int cookingTime;
    @Shadow private int cookingTimeTotal;
    @Shadow public abstract boolean isHeated();
    @Shadow public abstract ItemStack getStoredStack();
    @Shadow private void cookAndOutputItems(ItemStack stack, Level world) { throw new AssertionError(); }

    @Inject(method = {"addItemToCook", "removeItem"}, at = @At("HEAD"))
    private void auramchronos$edit(CallbackInfoReturnable<ItemStack> info) { Inputs.change(this); }

    @Override public Kitchen.Plate auramchronos$heat() {
        boolean wet = ((BlockEntity) (Object) this).getBlockState().getValue(BlockStateProperties.WATERLOGGED);
        boolean heated = isHeated();
        if (!wet && heated && getStoredStack().isEmpty()) cookingTime = 0;
        return new Kitchen.Plate(wet, heated, getStoredStack().isEmpty() ? 0 : 1,
                new int[] {cookingTime}, new int[] {cookingTimeTotal});
    }

    @Override public Interval auramchronos$cook(Cooking.Run run) {
        var owner = (BlockEntity) (Object) this;
        if (run.phase() == Cooking.Phase.BLOCKED) return Kitchen.spill(owner, inventory);
        if (run.phase() == Cooking.Phase.IDLE) return Interval.Rest.UNTIL_INPUT;
        if (run.phase() == Cooking.Phase.CALLBACK) {
            cookAndOutputItems(getStoredStack(), owner.getLevel());
            return Interval.Rest.NEXT_TURN;
        }
        if (run.phase() == Cooking.Phase.HEATING) {
            cookingTime++;
            return Interval.after(run.deadline(), turns -> cookingTime += turns);
        }
        cookingTime = Kitchen.cool(cookingTime, cookingTimeTotal, 1);
        return Interval.after(run.deadline(), turns -> cookingTime = Kitchen.cool(cookingTime, cookingTimeTotal, turns));
    }

    @Override public void auramchronos$listen(Interval.Handle handle) {
        Kitchen.listen((BlockEntity) (Object) this, inventory, handle, false);
    }
}

@Pseudo
@Mixin(targets = "vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity", remap = false)
abstract class ChronosPot implements Cooking.Heat<Kitchen.Plate> {
    @Shadow @Final private ItemStackHandler inventory;
    @Shadow @Final @Mutable protected ContainerData cookingPotData;
    @Shadow private int cookTime;
    @Shadow private int cookTimeTotal;
    @Shadow public abstract boolean isHeated();
    @Shadow public abstract ItemStack getMeal();
    @Shadow protected abstract boolean canCook(CookingPotRecipe recipe);
    @Shadow private boolean hasInput() { throw new AssertionError(); }
    @Shadow private Optional<CookingPotRecipe> getMatchingRecipe(RecipeWrapper slots) { throw new AssertionError(); }
    @Shadow private boolean processCooking(CookingPotRecipe recipe, CookingPotBlockEntity pot) { throw new AssertionError(); }
    @Shadow private boolean doesMealHaveContainer(ItemStack meal) { throw new AssertionError(); }
    @Shadow private void moveMealToOutput() { throw new AssertionError(); }
    @Shadow private void useStoredContainersOnMeal() { throw new AssertionError(); }
    @Unique private CookingPotRecipe auramchronos$recipe;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$data(CallbackInfo info) {
        if (MachineEngine.INSTALLED) cookingPotData = MachineEngine.data(this, cookingPotData);
    }

    @Override public Kitchen.Plate auramchronos$heat() {
        var recipe = isHeated() && hasInput() ? getMatchingRecipe(new RecipeWrapper(inventory)).orElse(null) : null;
        boolean ready = recipe != null && canCook(recipe);
        auramchronos$recipe = recipe;
        return new Kitchen.Plate(ready, cookTime, ready ? recipe.getCookTime() : cookTimeTotal);
    }

    @Override public Interval auramchronos$cook(Cooking.Run run) {
        var recipe = auramchronos$recipe;
        auramchronos$recipe = null;
        boolean dirty = false;
        Interval interval = Interval.Rest.UNTIL_INPUT;
        if (run.phase() == Cooking.Phase.CALLBACK) {
            dirty = processCooking(recipe, (CookingPotBlockEntity) (Object) this);
            interval = Interval.Rest.NEXT_TURN;
        } else if (run.phase() == Cooking.Phase.HEATING) {
            cookTimeTotal = recipe.getCookTime();
            cookTime++;
            interval = Interval.after(run.deadline(), turns -> cookTime += turns);
        } else if (run.phase() == Cooking.Phase.COOLING) {
            cookTime = Kitchen.cool(cookTime, cookTimeTotal, 1);
            interval = Interval.after(run.deadline(), turns -> cookTime = Kitchen.cool(cookTime, cookTimeTotal, turns));
        }
        var meal = getMeal();
        if (!meal.isEmpty()) {
            if (!doesMealHaveContainer(meal)) {
                moveMealToOutput();
                dirty = true;
            } else if (!inventory.getStackInSlot(7).isEmpty()) {
                useStoredContainersOnMeal();
                dirty = true;
            }
        }
        if (dirty) ((Kitchen.Updates) this).auramchronos$send();
        return dirty || recipe != null && recipe.getClass() != CookingPotRecipe.class ? Interval.Rest.NEXT_TURN : interval;
    }

    @Override public void auramchronos$listen(Interval.Handle handle) {
        Kitchen.listen((BlockEntity) (Object) this, inventory, handle, false);
    }
}
