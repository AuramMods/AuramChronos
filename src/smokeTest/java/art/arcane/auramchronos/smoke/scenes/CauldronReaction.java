package art.arcane.auramchronos.smoke.scenes;

import net.mehvahdjukaar.amendments.common.recipe.CauldronRecipeUtils;
import net.mehvahdjukaar.amendments.common.tile.LiquidCauldronBlockTile;
import net.mehvahdjukaar.amendments.events.behaviors.CauldronConversion;
import net.mehvahdjukaar.moonlight.api.fluids.SoftFluidStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Something useless lies in a full cauldron for a while. Then the right items go in, and they have to react at once. */
final class CauldronReaction implements Scene {
    private static final int IDLE = 120, LAYERS = 3;
    private ItemEntity useless;
    private Reaction reaction;

    /** Items that turn into something in a liquid. */
    private record Reaction(SoftFluidStack liquid, List<ItemStack> items, Item made) {}

    @Override public String mod() { return "amendments"; }

    private static List<ItemStack> copies(List<ItemStack> items) { return new ArrayList<>(items.stream().map(ItemStack::copy).toList()); }

    // Packs change recipes, so this takes the first one that works here. Vanilla tips arrows in a lingering potion.
    private static Reaction find(ServerLevel world) {
        var recipes = world.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream().sorted(Comparator.comparing(recipe -> recipe.getId())).toList();
        for (var full : List.of(PotionUtils.setPotion(new ItemStack(Items.LINGERING_POTION), Potions.POISON), new ItemStack(Items.HONEY_BOTTLE), new ItemStack(Items.MILK_BUCKET),
                new ItemStack(Items.LAVA_BUCKET), new ItemStack(Items.MUSHROOM_STEW), new ItemStack(Items.BEETROOT_SOUP), new ItemStack(Items.EXPERIENCE_BOTTLE))) {
            var liquid = SoftFluidStack.fromItem(full);
            if (liquid == null) continue;
            var several = ((SoftFluidStack) liquid.getFirst()).copyWithCount(LAYERS);
            var tries = new ArrayList<List<ItemStack>>();
            tries.add(List.of(new ItemStack(Items.ARROW, 8)));
            for (var recipe : recipes) {
                var parts = recipe.getIngredients().stream().filter(part -> !part.isEmpty()).toList();
                if (parts.size() < 2 || parts.size() > 4 || parts.stream().noneMatch(part -> part.test(full))) continue;
                boolean poured = false;
                var others = new ArrayList<ItemStack>();
                for (var part : parts) {
                    if (!poured && part.test(full)) poured = true;
                    else others.add(part.getItems()[0].copyWithCount(1));
                }
                if (others.stream().map(ItemStack::getItem).distinct().count() == others.size()) tries.add(others);
            }
            for (var items : tries) {
                var made = CauldronRecipeUtils.craft(world, false, LAYERS, several.copy(), copies(items));
                if (made != null && !made.craftedItem().isEmpty() && !made.craftedItem().is(Items.STICK)) return new Reaction(several, items, made.craftedItem().getItem());
            }
        }
        throw new AssertionError("Nothing reacts with any liquid here");
    }

    @Override public void build(ServerLevel world, BlockPos middle) {
        reaction = find(world);
        var state = CauldronConversion.getNewState(middle, world, reaction.liquid);
        if (state == null) throw new AssertionError("No cauldron holds " + reaction.liquid);
        world.setBlock(middle, state, 3);
        var tile = (LiquidCauldronBlockTile) world.getBlockEntity(middle);
        tile.getSoftFluidTank().setFluid(reaction.liquid.copy());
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
            for (var item : copies(reaction.items)) drop(world, middle, item);
        }
        var around = world.getEntitiesOfClass(ItemEntity.class, new AABB(middle).inflate(3), item -> item.getItem().is(reaction.made));
        if (turn > IDLE + 60 && around.isEmpty()) throw new AssertionError(reaction + " did not react: " + world.getEntitiesOfClass(ItemEntity.class, new AABB(middle).inflate(3)));
        return around.isEmpty() ? null : reaction.items + " became " + around.get(0).getItem();
    }
}
