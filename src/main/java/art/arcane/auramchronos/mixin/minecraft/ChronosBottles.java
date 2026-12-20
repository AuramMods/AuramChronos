package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.BrewingHeat;
import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineReads;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.VanillaMachines;
import art.arcane.auramchronos.api.Interval;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Arrays;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BrewingStandBlockEntity.class)
abstract class ChronosBottles implements MachineReads.Bottles, VanillaMachines.Bottles {
    @Shadow private NonNullList<ItemStack> items;
    @Shadow private boolean[] lastPotionCount;
    @Shadow private int brewTime;
    @Shadow private int fuel;
    @Shadow private Item ingredient;
    @Shadow @Final @Mutable protected ContainerData dataAccess;
    @Shadow private static boolean isBrewable(NonNullList<ItemStack> inventory) { throw new AssertionError(); }
    @Shadow private boolean[] getPotionBits() { throw new AssertionError(); }
    @Unique private static final TagKey<Block> auramchronos$heat = TagKey.create(Registries.BLOCK,
            new ResourceLocation("extraalchemy", "heat_source"));
    @Unique private static final TagKey<Block> auramchronos$conductor = TagKey.create(Registries.BLOCK,
            new ResourceLocation("extraalchemy", "heat_conductor"));
    @Unique private static final ResourceLocation auramchronos$crystal = new ResourceLocation("deep_aether", "bio_crystal");
    @Unique private VanillaMachines.Fire auramchronos$fire;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$menu(CallbackInfo info) {
        if (MachineEngine.INSTALLED) dataAccess = MachineEngine.data(this, dataAccess);
    }

    @Inject(method = {"load", "setItem", "clearContent"}, at = @At("HEAD"))
    private void auramchronos$write(CallbackInfo info) { MachineEngine.change(this); }

    @Inject(method = {"removeItem", "removeItemNoUpdate"}, at = @At("HEAD"))
    private void auramchronos$take(CallbackInfoReturnable<ItemStack> info) { MachineEngine.change(this); }

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void auramchronos$extra(Level world, BlockPos pos, BlockState state,
                                          BrewingStandBlockEntity stand, CallbackInfo info) {
        MachineEngine.change(stand);
    }

    @Override public void auramchronos$subscribe(Interval.Handle handle) {
        var stand = (BrewingStandBlockEntity) (Object) this;
        for (var stack : items) MachineEngine.watch(stack, handle);
        MachineEngine.watch(stand.getLevel(), stand.getBlockPos().below(), handle);
        MachineEngine.watch(stand.getLevel(), stand.getBlockPos().below(2), handle);
        if (auramchronos$fire != null) BrewingHeat.watch(handle);
    }

    @Override public String auramchronos$rejectBrew() {
        var stand = (BrewingStandBlockEntity) (Object) this;
        if (items.size() != 5) return "unknown brewing inventory";
        var world = stand.getLevel();
        var pos = stand.getBlockPos();
        var below = world.getBlockState(pos.below());
        boolean heated = below.is(auramchronos$heat) || below.is(auramchronos$conductor)
                && world.getBlockState(pos.below(2)).is(auramchronos$heat);
        auramchronos$fire = heated ? BrewingHeat.read() : null;
        if (heated && auramchronos$fire == null) return "unknown external heat schedule";
        var powder = items.get(4);
        return !powder.isEmpty() && !powder.is(Items.BLAZE_POWDER)
                && !auramchronos$crystal.equals(BuiltInRegistries.ITEM.getKey(powder.getItem())) ? "external fuel" : null;
    }

    @Override public VanillaMachines.Brew auramchronos$brew(boolean allowRefill) {
        if (allowRefill && (brewTime == 1 || fuel <= 0 && !items.get(4).isEmpty() && !items.get(4).is(Items.BLAZE_POWDER)
                || auramchronos$fire != null && auramchronos$fire.due(((BrewingStandBlockEntity) (Object) this).getLevel().getGameTime(), fuel)))
            return new VanillaMachines.Brew(brewTime, fuel, false, false, false, true);
        boolean refill = allowRefill && fuel <= 0 && items.get(4).is(Items.BLAZE_POWDER);
        return new VanillaMachines.Brew(brewTime, fuel, refill, !refill && isBrewable(items), items.get(3).is(ingredient));
    }

    @Override public Interval auramchronos$applyBrew(VanillaMachines.Brewing step) {
        var stand = (BrewingStandBlockEntity) (Object) this;
        var world = stand.getLevel();
        var state = stand.getBlockState();
        var pos = stand.getBlockPos();
        if (step == VanillaMachines.Brewing.CALLBACK) {
            BrewingStandBlockEntity.serverTick(world, pos, state, stand);
            return Interval.Rest.NEXT_TURN;
        }
        if (step == VanillaMachines.Brewing.REFUEL) {
            fuel = 20;
            items.get(4).shrink(1);
            stand.setChanged();
            step = VanillaMachines.brew(auramchronos$brew(false));
        }
        if (step == VanillaMachines.Brewing.CONTINUE) brewTime--;
        else if (step == VanillaMachines.Brewing.CANCEL) {
            brewTime = 0;
            stand.setChanged();
        } else if (step == VanillaMachines.Brewing.START) {
            fuel--;
            brewTime = 400;
            ingredient = items.get(3).getItem();
            stand.setChanged();
        }
        var bottles = getPotionBits();
        if (!Arrays.equals(bottles, lastPotionCount)) {
            lastPotionCount = bottles;
            var updated = state;
            for (int slot = 0; slot < bottles.length; slot++)
                updated = updated.setValue(BrewingStandBlock.HAS_BOTTLE[slot], bottles[slot]);
            world.setBlock(pos, updated, 2);
            if (updated != state) return Interval.Rest.NEXT_TURN;
        }
        if (fuel <= 0 && !items.get(4).isEmpty() || step == VanillaMachines.Brewing.CANCEL && fuel > 0)
            return Interval.Rest.NEXT_TURN;
        var fire = auramchronos$fire == null ? VanillaMachines.Fire.OFF : auramchronos$fire;
        return fire.schedule(world.getGameTime(), fuel, brewTime, steps -> brewTime -= steps);
    }

    @Override public MachineReads.Flags auramchronos$bottleFlags() {
        return MachineReads.Flags.read(!items.get(0).isEmpty(), !items.get(1).isEmpty(), !items.get(2).isEmpty(), lastPotionCount);
    }

    @WrapOperation(method = "serverTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BrewingStandBlockEntity;getPotionBits()[Z"))
    private static boolean[] auramchronos$flags(BrewingStandBlockEntity stand, Operation<boolean[]> original) {
        var runtime = Chronos.current(stand.getLevel(), Chronos.Site.BOTTLES);
        if (runtime == null || stand.getClass() != BrewingStandBlockEntity.class) return original.call(stand);
        var reads = runtime.reads();
        var previous = ((ChronosBottles) (Object) stand).lastPotionCount;
        if (reads.applyingBottles()) return reads.reuseBottles(stand, previous, null) ? previous : original.call(stand);
        var actual = original.call(stand);
        reads.reuseBottles(stand, previous, actual);
        return actual;
    }
}
