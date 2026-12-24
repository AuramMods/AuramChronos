package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Iterator;
import java.util.List;

@Mixin(Level.class)
abstract class ChronosTickOrder implements MachineEngine.Order {
    @Shadow @Final @Mutable protected List<TickingBlockEntity> blockEntityTickers;

    @Unique private MachineEngine auramchronos$engine;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$engine(CallbackInfo info) {
        if (MachineEngine.INSTALLED && (Object) this instanceof ServerLevel world)
            auramchronos$engine = new MachineEngine(world);
    }

    @Override public List<TickingBlockEntity> auramchronos$order() { return auramchronos$engine; }

    @Inject(method = "tickBlockEntities", at = @At("HEAD"))
    private void auramchronos$select(CallbackInfo info) {
        if (auramchronos$engine != null) blockEntityTickers = auramchronos$engine.tickers(blockEntityTickers);
    }

    @Inject(method = {"updateSkyBrightness", "setRainLevel"}, at = @At("RETURN"))
    private void auramchronos$sky(CallbackInfo info) {
        if (blockEntityTickers instanceof MachineEngine engine) engine.skyChanged();
    }

    @ModifyExpressionValue(method = "tickBlockEntities", at = @At(value = "INVOKE", remap = false,
            target = "Ljava/util/List;iterator()Ljava/util/Iterator;"))
    private Iterator<TickingBlockEntity> auramchronos$pass(Iterator<TickingBlockEntity> original) {
        return blockEntityTickers instanceof MachineEngine engine ? engine.begin() : original;
    }
}
