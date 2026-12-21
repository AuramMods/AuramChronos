package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Gateways;
import art.arcane.auramchronos.api.Inputs;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TheEndGatewayBlockEntity.class)
abstract class ChronosGateway extends BlockEntity implements Gateways.Portal {
    @Shadow private long age;
    @Shadow private int teleportCooldown;
    @Shadow private static void triggerCooldown(Level world, BlockPos pos, BlockState state, TheEndGatewayBlockEntity live) {
        throw new AssertionError();
    }

    protected ChronosGateway(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type, pos, state); }

    @Inject(method = {"isSpawning", "isCoolingDown", "getSpawnPercent", "getCooldownPercent"}, at = @At("HEAD"))
    private void auramchronos$observeGate(CallbackInfoReturnable<?> info) { Inputs.observe(this); }

    @Inject(method = "triggerEvent", at = @At("HEAD"))
    private void auramchronos$cooldown(int event, int data, CallbackInfoReturnable<Boolean> info) {
        if (event == 1) Inputs.change(this);
    }

    @Inject(method = "teleportEntity", at = @At("HEAD"))
    private static void auramchronos$transfer(Level world, BlockPos pos, BlockState state, Entity entity,
                                              TheEndGatewayBlockEntity live, CallbackInfo info) { Inputs.change(live); }

    @Inject(method = "teleportTick", at = @At("HEAD"))
    private static void auramchronos$extra(Level world, BlockPos pos, BlockState state, TheEndGatewayBlockEntity live,
                                          CallbackInfo info) { Inputs.change(live); }

    public Gateways.State auramchronos$gateway() { return new Gateways.State(age, teleportCooldown); }
    public void auramchronos$advanceGate(int turns) {
        age += turns;
        if (teleportCooldown > 0) teleportCooldown -= turns;
    }
    public void auramchronos$attention() {
        triggerCooldown(getLevel(), getBlockPos(), getBlockState(), (TheEndGatewayBlockEntity) (Object) this);
    }
    public void auramchronos$notifyGate() { setChanged(getLevel(), getBlockPos(), getBlockState()); }
}
