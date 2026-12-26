package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.dreamtinker.dreamtinker.tools.DreamtinkerModifiers;
import org.dreamtinker.dreamtinker.utils.DTModifierCheck;
import slimeknights.tconstruct.library.tools.item.IModifiable;

import java.util.function.Supplier;

/** Gear with a golden face draws every mob's attention. Each time a mob picks a target the mod goes through all the gear of everyone in sight. */
public final class Dreamtinker {
    private static final Patch PATCH = Patch.named("dreamtinker");

    private static final EquipmentSlot[] SLOTS = EquipmentSlot.values();

    private Dreamtinker() {}

    public static LivingEntity find(Mob mob, Supplier<LivingEntity> original) {
        // The mod searches a box this far from the mob's sides. The corner of that box is the farthest anyone can be.
        double reach = (Math.max(0, mob.getAttributeValue(Attributes.FOLLOW_RANGE)) + mob.getBbWidth() + mob.getBbHeight() + 16) * 1.74;
        return Rare.find(PATCH, mob, reach, PATCH, Dreamtinker::faced, original);
    }

    // Reading a trait off someone's gear is slow, and hardly any mob carries a tool that can have one.
    private static boolean faced(LivingEntity living) {
        for (var slot : SLOTS) if (living.getItemBySlot(slot).getItem() instanceof IModifiable)
            return DTModifierCheck.getEntityModifierNum(living, DreamtinkerModifiers.Ids.golden_face) > 0;
        return false;
    }
}
