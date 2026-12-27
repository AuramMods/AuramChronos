package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;
import virtuoel.pehkui.api.ScaleModifiers;
import virtuoel.pehkui.api.ScaleTypes;

import java.util.ArrayList;
import java.util.List;

/** Two ordinary stands, one large, one small, one resized in place and one whose height follows reach. */
final class InteractionBoxes implements Scene {
    private final List<ArmorStand> row = new ArrayList<>();

    @Override public String mod() { return "pehkui"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        for (int i = 0; i < 6; i++) {
            var stand = new ArmorStand(world, middle.getX() - 10 + 4 * i + .5, middle.getY(), middle.getZ() + .5);
            stand.setNoGravity(true);
            if (!world.addFreshEntity(stand)) throw new AssertionError("Cannot spawn armor stand " + i);
            row.add(stand);
        }
        for (int i : List.of(2, 3)) {
            float scale = i == 2 ? 2 : .5f;
            ScaleTypes.INTERACTION_BOX_WIDTH.getScaleData(row.get(i)).setScale(scale);
            ScaleTypes.INTERACTION_BOX_HEIGHT.getScaleData(row.get(i)).setScale(scale);
        }
        ScaleTypes.INTERACTION_BOX_HEIGHT.getScaleData(row.get(5)).getBaseValueModifiers().add(ScaleModifiers.REACH_MULTIPLIER);
        search(world, false, false);
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        search(world, turn > 5, turn > 5);
        if (turn == 5) {
            ScaleTypes.INTERACTION_BOX_WIDTH.getScaleData(row.get(4)).setScale(2);
            var tag = new CompoundTag();
            tag.putFloat("scale", .5f);
            ScaleTypes.INTERACTION_BOX_HEIGHT.getScaleData(row.get(4)).readNbt(tag);
            search(world, true, false);
            // Pehkui marks dependents for sync. Their cached values expire on the next tick.
            ScaleTypes.REACH.getScaleData(row.get(5)).setScale(2);
        }
        return turn < 10 ? null : "both searches found exactly the expected stands before and after resizing";
    }

    private void search(ServerLevel world, boolean resized, boolean longerReach) {
        var box = row.get(0).getBoundingBox();
        var center = box.getCenter();
        var strip = new AABB(box.minX, center.y - .01, center.z - .01, row.get(5).getX() + 1, center.y + .01, center.z + .01);
        check(world, strip, 0, 1, 2, 3, 4, 5);
        check(world, strip.move(0, 0, box.getZsize() * .375), 0, 1, 2, 4, 5);
        check(world, strip.move(0, 0, box.getZsize() * .75), resized ? List.of(2, 4) : List.of(2));
        check(world, strip.move(0, box.getYsize() * .375, 0), resized ? List.of(0, 1, 2, 5) : List.of(0, 1, 2, 4, 5));
        check(world, strip.move(0, box.getYsize() * .75, 0), longerReach ? List.of(2, 5) : List.of(2));
    }

    private void check(ServerLevel world, AABB area, Integer... expected) {
        check(world, area, List.of(expected));
    }

    private void check(ServerLevel world, AABB area, List<Integer> expected) {
        var all = world.getEntities((Entity) null, area, row::contains).stream().map(row::indexOf).sorted().toList();
        var typed = world.getEntitiesOfClass(ArmorStand.class, area, row::contains).stream().map(row::indexOf).sorted().toList();
        if (!all.equals(expected) || !typed.equals(expected))
            throw new AssertionError(area + " expected " + expected + " got " + all + " and " + typed);
    }
}
