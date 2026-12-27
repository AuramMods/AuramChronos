package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import org.dreamtinker.dreamtinker.tools.DreamtinkerModifiers;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.MaterialNBT;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import slimeknights.tconstruct.tools.data.material.MaterialIds;

import java.util.ArrayList;
import java.util.List;

/** Each group sees only its own villager. Even the husks at the corners must prefer a golden face. */
final class GoldenFace implements Scene {
    private static final int HALF = 20;
    private record Group(Mob cow, Mob villager, List<Mob> husks) {
        /** How many went for the villager. Dreamtinker only counts a wearer the mob can see and may attack. */
        int check(boolean wearing, int turn) {
            int drawn = 0;
            for (var husk : husks) {
                boolean draws = wearing && husk.canAttack(villager) && husk.hasLineOfSight(villager);
                var expected = draws ? villager : cow;
                husk.setTarget(null);
                husk.setTarget(cow);
                if (husk.getTarget() != expected) throw new AssertionError(husk + " chose " + husk.getTarget() + " instead of " + expected + " in turn " + turn);
                if (draws) drawn++;
            }
            return drawn;
        }
    }

    private Group always, later, never;
    private ItemStack helmet;

    @Override public String mod() { return "dreamtinker"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        Scenes.pen(world, middle, 18);
        always = group(world, middle.west(12));
        later = group(world, middle);
        never = group(world, middle.east(12));
        var item = (IModifiable) BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("tconstruct", "plate_helmet"));
        // Random materials bring traits of their own, and some of those decide who is attacked.
        var tool = ToolStack.createTool(item.asItem(), item.getToolDefinition(), MaterialNBT.builder().add(MaterialIds.iron).add(MaterialIds.iron).build());
        tool.addModifier(DreamtinkerModifiers.Ids.golden_face, 1);
        helmet = tool.createStack();
        always.villager.setItemSlot(EquipmentSlot.HEAD, helmet.copy());
    }

    private static Group group(ServerLevel world, BlockPos center) {
        var cow = Scenes.put(world, EntityType.COW, center.east(2));
        var villager = Scenes.put(world, EntityType.VILLAGER, center);
        cow.setNoAi(true);
        villager.setNoAi(true);
        var husks = new ArrayList<Mob>();
        for (int x = -3; x <= 3; x += 2) for (int z = -4; z <= 4; z += 8) {
            var husk = Scenes.put(world, EntityType.HUSK, center.offset(x, 0, z));
            husk.setNoAi(true);
            var range = husk.getAttribute(Attributes.FOLLOW_RANGE);
            range.removeModifiers();
            range.setBaseValue(4.5);
            husks.add(husk);
        }
        return new Group(cow, villager, husks);
    }

    private int start = -1, drawn;

    @Override public String watch(ServerLevel world, BlockPos middle, int now) {
        // Whoever was just put down is not found by any search until its chunk is ready.
        if (start < 0) {
            for (var group : List.of(always, later, never))
                if (!world.getEntitiesOfClass(Mob.class, group.villager.getBoundingBox()).contains(group.villager)) return null;
            start = now;
        }
        int turn = now - start;
        drawn += always.check(true, turn) + later.check(turn >= HALF, turn) + never.check(false, turn);
        // Put it on after this turn's searches. The very next turn must include the new wearer.
        if (turn == HALF - 1) later.villager.setItemSlot(EquipmentSlot.HEAD, helmet);
        if (turn + 1 < HALF * 2) return null;
        // Eight husks for all of it and eight for half of it, less the few turns in which one looked the other way.
        if (drawn < 8 * HALF * 5 / 2) throw new AssertionError("Only " + drawn + " times was anybody drawn by a golden face");
        return "24 husks chose the cow until a golden face was in their box";
    }
}
