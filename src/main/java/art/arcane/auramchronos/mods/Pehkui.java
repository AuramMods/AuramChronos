package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import virtuoel.pehkui.api.ScaleData;
import virtuoel.pehkui.api.ScaleType;
import virtuoel.pehkui.api.ScaleTypes;

/** Pehkui asks for both interaction scales of every entity in every section an area search visits. */
public final class Pehkui {
    private static final Patch PATCH = Patch.named("pehkui");

    private Pehkui() {}

    public interface Cached {
        float auramchronos$cachedScale();
    }

    public interface Boxes {
        void auramchronos$remember(boolean width, Cached scale);
        @Nullable Cached auramchronos$interaction(boolean width);
    }

    // Keep links to the same two records Pehkui installs once per entity, even if Chronos is switched on later.
    public static void remember(ScaleType type, ScaleData data) {
        if (type != ScaleTypes.INTERACTION_BOX_WIDTH && type != ScaleTypes.INTERACTION_BOX_HEIGHT) return;
        if (data instanceof Cached cached && data.getClass() == ScaleData.class && data.getEntity() instanceof Boxes boxes
                && !(data.getEntity() instanceof Player)) boxes.auramchronos$remember(type == ScaleTypes.INTERACTION_BOX_WIDTH, cached);
    }

    // Pehkui clears this field to NaN on each tick and on updates. Only Pehkui fills it, after all modifiers and
    // config limits. Even a modifier reading another scale sees exactly the lifetime of Pehkui's own answer.
    static boolean normal(@Nullable Cached scale) {
        return scale != null && scale.auramchronos$cachedScale() == 1.0f;
    }

    public static float scale(Entity entity, boolean width, Operation<Float> original) {
        if (!PATCH.on() || !(entity instanceof Boxes boxes) || !(entity.level() instanceof ServerLevel)) return original.call(entity);
        if (PATCH.checking()) return Sure.checked(PATCH, () -> normal(boxes.auramchronos$interaction(width)) ? 1.0f : null,
                () -> original.call(entity), Float::equals);
        return normal(boxes.auramchronos$interaction(width)) ? 1.0f : original.call(entity);
    }
}
