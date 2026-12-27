package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import org.dreamtinker.dreamtinker.tools.DreamtinkerModifiers;
import org.dreamtinker.dreamtinker.utils.DTModifierCheck;
import slimeknights.tconstruct.library.tools.item.IModifiable;

import java.util.function.Supplier;

/** Gear with a golden face draws every mob's attention. */
public final class Dreamtinker {
    private static final Patch PATCH = Patch.named("dreamtinker");
    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();
    private static final double SPARE = 16;

    private Dreamtinker() {}

    public static LivingEntity find(Mob mob, Supplier<LivingEntity> original) {
        if (!PATCH.on()) return original.get();
        double radius = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        if (!(radius > 0)) return original.get();
        // Pehkui lets a search meet a larger box than the one a mob walks with, so leave room for that.
        return Rare.find(PATCH, mob, radius + SPARE, (asker, bearer, reach) -> inBox(asker.getBoundingBox(), reach, bearer.getBoundingBox()),
                PATCH, Dreamtinker::faced, original);
    }

    // Test live bounds only when the list actually contains a wearer. A corner or a large entity can be outside a sphere.
    static boolean inBox(AABB asker, double reach, AABB bearer) {
        return asker.inflate(reach).intersects(bearer);
    }

    private static boolean faced(LivingEntity living) {
        for (var slot : SLOTS) {
            var stack = living.getItemBySlot(slot);
            if (stack != null && stack.getItem() instanceof IModifiable)
                return DTModifierCheck.getEntityModifierNum(living, DreamtinkerModifiers.Ids.golden_face) > 0;
        }
        return false;
    }
}
