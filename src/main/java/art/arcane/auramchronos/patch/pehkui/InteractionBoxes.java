package art.arcane.auramchronos.patch.pehkui;

import art.arcane.auramchronos.mods.Pehkui;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import virtuoel.pehkui.api.ScaleData;
import virtuoel.pehkui.api.ScaleType;

@Mixin(Entity.class)
abstract class InteractionBoxes implements Pehkui.Boxes {
    @Shadow protected boolean firstTick;
    @Unique private Pehkui.Cached auramchronos$width, auramchronos$height;

    @Override public void auramchronos$remember(boolean width, Pehkui.Cached scale) {
        if (width) auramchronos$width = scale;
        else auramchronos$height = scale;
    }

    @Override public Pehkui.Cached auramchronos$interaction(boolean width) {
        return firstTick ? null : width ? auramchronos$width : auramchronos$height;
    }
}

@Pseudo
@Mixin(targets = "virtuoel.pehkui.api.ScaleData", remap = false)
abstract class CurrentScale implements Pehkui.Cached {
    @Shadow(remap = false) private float cachedScale;

    @Override public float auramchronos$cachedScale() { return cachedScale; }
}

@Pseudo
@Mixin(targets = "virtuoel.pehkui.util.ScaleCachingUtils", remap = false)
abstract class ScaleLinks {
    @Inject(method = "setCachedData", at = @At("RETURN"), remap = false)
    private static void auramchronos$installed(ScaleData[] cache, ScaleType type, ScaleData data, CallbackInfo ci) {
        Pehkui.remember(type, data);
    }
}

// Both of Pehkui's section redirects call these exact overloads. Leave interpolated calls alone.
@Pseudo
@Mixin(targets = "virtuoel.pehkui.util.ScaleUtils", remap = false)
abstract class InteractionScales {
    @WrapMethod(method = "getInteractionBoxWidthScale(Lnet/minecraft/world/entity/Entity;)F", remap = false)
    private static float auramchronos$width(Entity entity, Operation<Float> original) {
        return Pehkui.scale(entity, true, original);
    }

    @WrapMethod(method = "getInteractionBoxHeightScale(Lnet/minecraft/world/entity/Entity;)F", remap = false)
    private static float auramchronos$height(Entity entity, Operation<Float> original) {
        return Pehkui.scale(entity, false, original);
    }
}
