package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TheEndGatewayBlockEntity.class)
abstract class ChronosGatewayProbe {
    @Inject(method = "teleportTick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, TheEndGatewayBlockEntity gate, CallbackInfo info) {
        EngineReplay.visit(gate, true);
    }

    @Inject(method = "teleportEntity", at = @At("HEAD"))
    private static void chronosSmoke$teleport(Level world, BlockPos pos, BlockState state, Entity entity,
                                               TheEndGatewayBlockEntity gate, CallbackInfo info) {
        EngineReplay.effect(gate, "teleport");
        if ("chronos".equals(System.getProperty("auram.smoke"))) System.out.println("Chronos gateway " + pos + " received " + entity);
    }

    @Inject(method = "triggerCooldown", at = @At("HEAD"))
    private static void chronosSmoke$pulse(Level world, BlockPos pos, BlockState state, TheEndGatewayBlockEntity gate, CallbackInfo info) {
        EngineReplay.effect(gate, "pulse");
    }
}
