package art.arcane.auramchronos.smoke.scenes;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Incendium dresses the armour stands of its castle the moment they appear. The pack only lets it roll the gear for those. */
final class CastleStands implements Scene {
    private static final int LATEST = 100;
    /** Each piece has a chance of three in ten, so a crowd is needed to be sure of one. */
    private static final int CROWD = 24;
    private final List<ArmorStand> crowd = new ArrayList<>(), armed = new ArrayList<>(), plain = new ArrayList<>();
    private ItemEntity drop;

    @Override public String mod() { return "incendium"; }

    private void stand(List<ArmorStand> list, ServerLevel world, BlockPos pos, String... tags) {
        var stand = new ArmorStand(world, pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        for (var tag : tags) stand.addTag(tag);
        world.addFreshEntity(stand);
        list.add(stand);
    }

    @Override public void build(ServerLevel world, BlockPos middle) {
        for (int index = 0; index < CROWD; index++) stand(crowd, world, middle.offset(index % 8 * 2 - 7, 0, index / 8 * 2 - 8), "randomize");
        stand(armed, world, middle.east(2), "sword");
        stand(armed, world, middle.east(4), "in.sword");
        stand(armed, world, middle.west(2), "sword", "in.sword");
        stand(plain, world, middle.west(4));
        drop = new ItemEntity(world, middle.getX() + .5, middle.getY(), middle.getZ() + 3.5, new ItemStack(Items.COBBLESTONE, 3));
        drop.setNeverPickUp();
        world.addFreshEntity(drop);
    }

    private static boolean dressed(ArmorStand stand) {
        for (var slot : EquipmentSlot.values()) if (slot.isArmor() && !stand.getItemBySlot(slot).isEmpty()) return true;
        return false;
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        boolean seen = drop.getTags().contains("in.checked");
        for (var list : List.of(crowd, armed, plain)) for (var stand : list) seen &= stand.getTags().contains("in.checked");
        if (!seen) {
            if (turn > LATEST) throw new AssertionError("Incendium never looked at the new arrivals");
            return null;
        }
        if (crowd.stream().noneMatch(CastleStands::dressed)) throw new AssertionError("None of " + CROWD + " stands got any armour");
        for (var stand : armed) if (stand.getMainHandItem().isEmpty()) throw new AssertionError("No sword for " + stand.getTags());
        for (var stand : plain) if (dressed(stand) || !stand.getMainHandItem().isEmpty()) throw new AssertionError("A plain stand was dressed");
        if (!drop.getItem().is(Items.COBBLESTONE) || drop.getItem().getCount() != 3) throw new AssertionError("The drop became " + drop.getItem());
        return "armour in the crowd, three swords, a plain stand and a drop left alone";
    }
}
