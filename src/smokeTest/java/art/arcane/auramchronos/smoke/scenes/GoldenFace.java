package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import org.dreamtinker.dreamtinker.tools.DreamtinkerModifiers;
import slimeknights.tconstruct.library.tools.helper.ToolBuildHandler;
import slimeknights.tconstruct.library.tools.item.IModifiable;

/** A husk told to attack a cow does so, until somebody in sight puts on a golden face. */
final class GoldenFace implements Scene {
    private Mob husk, cow, villager;

    @Override public String mod() { return "dreamtinker"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 6);
        husk = Scenes.put(world, EntityType.HUSK, middle);
        cow = Scenes.put(world, EntityType.COW, middle.offset(3, 0, 0));
        villager = Scenes.put(world, EntityType.VILLAGER, middle.offset(-3, 0, 0));
        for (var mob : new Mob[]{husk, cow, villager}) {
            mob.setNoAi(true);
            mob.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100_000, 4));
        }
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn == 40) {
            husk.setTarget(cow);
            if (husk.getTarget() != cow) throw new AssertionError("The husk would not go for the cow but for " + husk.getTarget());
            husk.setTarget(null);
            var helmet = (IModifiable) BuiltInRegistries.ITEM.get(new ResourceLocation("tconstruct", "plate_helmet"));
            var tool = ToolBuildHandler.buildToolRandomMaterials(helmet, world.random);
            tool.addModifier(DreamtinkerModifiers.Ids.golden_face, 1);
            villager.setItemSlot(EquipmentSlot.HEAD, tool.createStack());
        }
        if (turn < 60) return null;
        husk.setTarget(cow);
        if (husk.getTarget() != villager) throw new AssertionError("The golden face was ignored for " + husk.getTarget());
        return "the husk preferred the golden face";
    }
}
