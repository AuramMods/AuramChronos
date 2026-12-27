package art.arcane.auramchronos.smoke.scenes;

import com.buuz135.industrial.module.ModuleResourceProduction;
import com.hrznstudio.titanium.block.tile.PoweredTile;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

import java.util.TreeSet;

/** Both machines have a slot they cannot smelt and another they can. */
final class StoneWorks implements Scene {
    private IItemHandler stoneInput, stoneOutput, furnaceInput, furnaceOutput;

    @Override public String mod() { return "industrialforegoing"; }

    private static PoweredTile<?> place(ServerLevel world, BlockPos pos, Block block) {
        world.setBlock(pos, block.defaultBlockState(), 2);
        var tile = (PoweredTile<?>) world.getBlockEntity(pos);
        var power = tile.getEnergyStorage();
        power.setEnergyStored(power.getMaxEnergyStored());
        return tile;
    }

    private static IItemHandler load(PoweredTile<?> tile, String name, Item item) {
        var input = (IItemHandlerModifiable) tile.getHandlerFromName(name);
        input.setStackInSlot(0, new ItemStack(Items.STRUCTURE_VOID));
        input.setStackInSlot(1, new ItemStack(item));
        return input;
    }

    @Override public void build(ServerLevel world, BlockPos middle) {
        // The last stage defaults to smelting. Dry tanks keep the generator from supplying more cobblestone.
        var factory = place(world, middle, ModuleResourceProduction.MATERIAL_STONEWORK_FACTORY.getLeft().get());
        stoneInput = load(factory, "inventoryThird", Items.COBBLESTONE);
        stoneOutput = (IItemHandler) factory.getHandlerFromName("inventoryFour");
        var furnace = place(world, middle.east(3), ModuleResourceProduction.RESOURCEFUL_FURNACE.getLeft().get());
        furnaceInput = load(furnace, "input", Items.CLAY_BALL);
        furnaceOutput = (IItemHandler) furnace.getHandlerFromName("output");
    }

    /** The kinds of thing that came out so far. Which recipe wins depends on the pack, but not on Chronos. */
    private static TreeSet<String> made(IItemHandler input, IItemHandler output) {
        var untouched = input.getStackInSlot(0);
        if (!untouched.is(Items.STRUCTURE_VOID) || untouched.getCount() != 1) throw new AssertionError("Consumed the structure void");
        var made = new TreeSet<String>();
        for (int slot = 0; slot < output.getSlots(); slot++) if (!output.getStackInSlot(slot).isEmpty()) made.add(output.getStackInSlot(slot).getItem().toString());
        return made;
    }

    @Override public String watch(ServerLevel world, BlockPos middle, int turn) {
        var stone = made(stoneInput, stoneOutput);
        var fired = made(furnaceInput, furnaceOutput);
        return stone.isEmpty() || fired.isEmpty() ? null : "cobblestone became " + stone + ", clay became " + fired + ", both structure voids untouched";
    }
}
