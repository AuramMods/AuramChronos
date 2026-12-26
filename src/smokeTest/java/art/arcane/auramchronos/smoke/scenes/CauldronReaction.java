package art.arcane.auramchronos.smoke.scenes;

import net.mehvahdjukaar.amendments.common.tile.LiquidCauldronBlockTile;
import net.mehvahdjukaar.amendments.events.behaviors.CauldronConversion;
import net.mehvahdjukaar.moonlight.api.fluids.SoftFluidStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.phys.AABB;

/** Something useless lies in a cauldron of lingering potion for a while. Then arrows go in, and they have to turn into tipped ones at once. */
final class CauldronReaction implements Scene {
    private static final int IDLE = 120;
    private ItemEntity useless;

    @Override public String mod() { return "amendments"; }

    @Override public void build(ServerLevel world, BlockPos middle) {
        var potion = PotionUtils.setPotion(new ItemStack(Items.LINGERING_POTION), Potions.POISON);
        var state = CauldronConversion.getNewState(middle, world, potion);
        if (state == null) throw new AssertionError("No cauldron holds a lingering potion");
        world.setBlock(middle, state, 3);
        var tile = (LiquidCauldronBlockTile) world.getBlockEntity(middle);
        tile.getSoftFluidTank().setFluid(((SoftFluidStack) SoftFluidStack.fromItem(potion).getFirst()).copyWithCount(3));
        tile.setChanged();
        useless = drop(world, middle, new ItemStack(Items.STICK, 3));
    }

    private static ItemEntity drop(ServerLevel world, BlockPos middle, ItemStack stack) {
        var item = new ItemEntity(world, middle.getX() + .5, middle.getY() + .9, middle.getZ() + .5, stack, 0, 0, 0);
        item.setUnlimitedLifetime();
        item.setNeverPickUp();
        world.addFreshEntity(item);
        return item;
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        if (turn < IDLE) return null;
        if (turn == IDLE) {
            if (!useless.isAlive() || useless.getItem().getCount() != 3) throw new AssertionError("The sticks did not stay: " + useless);
            useless.discard();
            drop(world, middle, new ItemStack(Items.ARROW, 8));
        }
        var around = world.getEntitiesOfClass(ItemEntity.class, new AABB(middle).inflate(3), item -> item.getItem().is(Items.TIPPED_ARROW));
        if (turn > IDLE + 60 && around.isEmpty()) throw new AssertionError("The arrows never turned: " + world.getEntitiesOfClass(ItemEntity.class, new AABB(middle).inflate(3)));
        return around.isEmpty() ? null : around.get(0).getItem().getCount() + " arrows were tipped";
    }
}
