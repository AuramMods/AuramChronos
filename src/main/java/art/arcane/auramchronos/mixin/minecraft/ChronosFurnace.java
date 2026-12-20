package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.Cooking;
import art.arcane.auramchronos.FurnaceServices;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.item.crafting.Recipe;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class ChronosFurnace implements Cooking.Heat<Cooking.Oven> {
    @Unique private long auramchronos$blockedAt = -1;
    @Shadow int litTime;
    @Shadow int cookingProgress;
    @Shadow int cookingTotalTime;
    @Shadow protected NonNullList<ItemStack> items;
    @Shadow @Final @Mutable protected ContainerData dataAccess;
    @Shadow @Final private RecipeManager.CachedCheck<Container, ? extends AbstractCookingRecipe> quickCheck;
    @Shadow private boolean canBurn(RegistryAccess registries, Recipe<?> recipe, NonNullList<ItemStack> inventory, int size) {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$menu(CallbackInfo info) {
        if (MachineEngine.INSTALLED) dataAccess = MachineEngine.data(this, dataAccess);
    }

    @Inject(method = {"load", "setItem", "clearContent"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) { MachineEngine.change(this); }

    @Inject(method = {"removeItem", "removeItemNoUpdate"}, at = @At("HEAD"))
    private void auramchronos$take(CallbackInfoReturnable<ItemStack> info) { MachineEngine.change(this); }

    @Inject(method = "isLit", at = @At("HEAD"))
    private void auramchronos$lit(CallbackInfoReturnable<Boolean> info) { MachineEngine.observe(this); }

    @Unique private static boolean auramchronos$fixed(Recipe<?> recipe) {
        return recipe != null && (recipe.getClass() == SmeltingRecipe.class
                || recipe.getClass() == SmokingRecipe.class || recipe.getClass() == BlastingRecipe.class);
    }

    @WrapOperation(method = "serverTick", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;canBurn(Lnet/minecraft/core/RegistryAccess;Lnet/minecraft/world/item/crafting/Recipe;Lnet/minecraft/core/NonNullList;I)Z"))
    private static boolean auramchronos$ignition(AbstractFurnaceBlockEntity oven, RegistryAccess registries,
            Recipe<?> recipe, NonNullList<ItemStack> inventory, int size, Operation<Boolean> original) {
        boolean possible = original.call(oven, registries, recipe, inventory, size);
        if (MachineEngine.INSTALLED && !possible && !inventory.get(2).isEmpty() && auramchronos$fixed(recipe))
            ((ChronosFurnace) (Object) oven).auramchronos$blockedAt = Inputs.revision(oven);
        return possible;
    }

    @Override public Cooking.Oven auramchronos$heat() {
        var machine = (AbstractFurnaceBlockEntity) (Object) this;
        boolean input = !items.get(0).isEmpty();
        boolean supplied = input && !items.get(1).isEmpty();
        if (litTime <= 1 || !input || cookingProgress < 0 || cookingProgress >= cookingTotalTime - 1)
            return new Cooking.Oven(litTime, cookingProgress, cookingTotalTime, supplied, input, true);
        var world = machine.getLevel();
        var recipe = quickCheck.getRecipeFor(machine, world).orElse(null);
        boolean stable = auramchronos$fixed(recipe);
        boolean valid = canBurn(world.registryAccess(), recipe, items, machine.getMaxStackSize());
        return new Cooking.Oven(litTime, cookingProgress, cookingTotalTime, supplied, valid, stable);
    }

    @Override public Interval auramchronos$cook(Cooking.Run run) {
        var machine = (AbstractFurnaceBlockEntity) (Object) this;
        boolean heating = run.phase() == Cooking.Phase.HEATING;
        if (run.phase() == Cooking.Phase.CALLBACK) {
            auramchronos$blockedAt = -1;
            AbstractFurnaceBlockEntity.serverTick(machine.getLevel(), machine.getBlockPos(), machine.getBlockState(), machine);
            if (litTime == 0 && cookingProgress == 0 && auramchronos$blockedAt == Inputs.revision(machine))
                return Interval.Rest.UNTIL_INPUT;
            return Interval.Rest.NEXT_TURN;
        }
        if (run.phase() == Cooking.Phase.IDLE) {
            FurnaceServices.publish(machine, false);
            return Interval.Rest.UNTIL_INPUT;
        }
        if (run.phase() == Cooking.Phase.COOLING) {
            cookingProgress = Math.min(cookingTotalTime, Math.max(0, cookingProgress - 2));
            FurnaceServices.publish(machine, false);
            if (cookingProgress == 0) return Interval.Rest.UNTIL_INPUT;
        } else {
            litTime--;
            cookingProgress = heating ? cookingProgress + 1 : 0;
            FurnaceServices.publish(machine, heating);
        }
        return new Cooking.Flame(litTime, cookingProgress, run.phase()).until(run.deadline(), flame -> {
            litTime = flame.burn();
            cookingProgress = flame.progress();
        });
    }

    @Override public void auramchronos$listen(Interval.Handle handle) {
        for (var item : items) MachineEngine.watch(item, handle);
        if (litTime <= 0 || items.get(0).isEmpty()) return;
        var machine = (AbstractFurnaceBlockEntity) (Object) this;
        boolean heating = cookingProgress > 0;
        if (FurnaceServices.recurring(heating)) handle.eachTurn(() -> {
            if (FurnaceServices.SHARED_RECIPES) quickCheck.getRecipeFor(machine, machine.getLevel());
            if (heating) FurnaceServices.publish(machine, true);
        });
    }

    @Unique private String auramchronos$state(AbstractFurnaceBlockEntity furnace) {
        return litTime + ":" + cookingProgress + ":" + cookingTotalTime + ":" + furnace.getItem(0).getCount()
                + ":" + furnace.getItem(1).getCount() + ":" + furnace.getItem(2).getCount();
    }

    @WrapMethod(method = "serverTick")
    private static void auramchronos$trace(Level world, BlockPos pos, BlockState state, AbstractFurnaceBlockEntity furnace,
                                    Operation<Void> original) {
        if (MachineEngine.INSTALLED) {
            MachineEngine.change(furnace);
            original.call(world, pos, state, furnace);
            return;
        }
        Chronos.Site site = furnace.getClass() == SmokerBlockEntity.class ? Chronos.Site.SMOKER : Chronos.Site.FURNACE;
        var runtime = Chronos.current(world, site);
        if (runtime == null || site == Chronos.Site.FURNACE && furnace.getClass() != FurnaceBlockEntity.class) {
            original.call(world, pos, state, furnace);
            return;
        }
        var fields = (ChronosFurnace) (Object) furnace;
        String before = runtime.recording() ? fields.auramchronos$state(furnace) : null;
        var frame = runtime.enter(furnace, fields.litTime, fields.cookingProgress, site);
        long start = System.nanoTime();
        try { original.call(world, pos, state, furnace); }
        finally { runtime.leave(frame); }
        long end = System.nanoTime();
        runtime.record(world, pos, furnace, site, start, end, 1, before,
                runtime.recording() ? fields.auramchronos$state(furnace) : null, frame.reason());
    }

    @WrapOperation(method = "serverTick", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, ordinal = 0,
            target = "Lnet/minecraft/world/level/block/entity/AbstractFurnaceBlockEntity;cookingProgress:I"))
    private static void auramchronos$increment(AbstractFurnaceBlockEntity furnace, int value, Operation<Void> original,
                                        @Local Recipe<?> recipe) {
        if (MachineEngine.INSTALLED) {
            original.call(furnace, value);
            return;
        }
        var runtime = Chronos.current(furnace.getLevel(), furnace.getClass() == SmokerBlockEntity.class
                ? Chronos.Site.SMOKER : Chronos.Site.FURNACE);
        var fields = (ChronosFurnace) (Object) furnace;
        if (runtime == null || !runtime.advance(furnace, recipe, fields.litTime, fields.cookingProgress,
                fields.cookingTotalTime, value, result -> original.call(furnace, result))) original.call(furnace, value);
    }
}
