package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.LecternMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.properties.ComparatorMode;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.items.IItemHandler;

import java.util.ArrayList;
import java.util.List;

final class EngineSignalReplay {
    private static final BlockPos SHELF = new BlockPos(335, 55, 12);
    private static final BlockPos DIODE = SHELF.east();
    private static final BlockPos DESK = SHELF.west(5);
    private static final BlockPos WATER = SHELF.south(8);
    private static final BlockPos DROP = WATER.south(6);
    private record Sample(int books, int output, boolean powered, int page, boolean pulse,
                          boolean water, boolean bucket, boolean triggered, int items, int received) {}
    private final List<Sample> original = new ArrayList<>();
    private FakePlayer reader;
    private LecternMenu menu;
    private IItemHandler books;

    static ItemStack book() {
        var book = new ItemStack(Items.WRITTEN_BOOK);
        var pages = new ListTag();
        for (var text : List.of("first", "second", "third")) pages.add(StringTag.valueOf("\"" + text + "\""));
        book.getOrCreateTag().put("pages", pages);
        book.getTag().putString("title", "A signal");
        book.getTag().putString("author", "Chronos");
        return book;
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            for (var pos : List.of(DIODE, SHELF, DESK, WATER, DROP, DROP.east())) {
                if (world.getBlockEntity(pos) instanceof Container inventory) inventory.clearContent();
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 18);
            }
            world.setBlock(SHELF, Blocks.CHISELED_BOOKSHELF.defaultBlockState(), 18);
            world.setBlock(DIODE, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.WEST), 18);
            world.setBlock(DESK, Blocks.LECTERN.defaultBlockState(), 18);
            for (var direction : Direction.values()) if (direction != Direction.WEST)
                world.setBlock(WATER.east().relative(direction), Blocks.STONE.defaultBlockState(), 18);
            world.setBlock(WATER, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST), 18);
            world.setBlock(DROP, Blocks.DROPPER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST), 18);
            world.setBlock(DROP.east(), Blocks.BARREL.defaultBlockState(), 18);
            for (var pos : List.of(SHELF, DIODE, DESK, WATER, DROP))
                witness.storage(world.getBlockEntity(pos), this, "no recurring server slot");
            witness.event(world.getBlockEntity(SHELF), "occupancy", this, "simulated insertion", "two slots", "removal");
            witness.event(world.getBlockEntity(DIODE), "compare", this, "cross-chunk analog", "subtract", "side changes");
            witness.scheduled(world.getBlockEntity(DESK), "page-pulse", this, "book placement", "page turns", "reset", "take book");
            for (var pos : List.of(WATER, DROP))
                witness.event(world.getBlockEntity(pos), "trigger", this, "rise", "held", "fall", "second pulse", "dispense");
            inventory(world, WATER).setItem(0, new ItemStack(Items.WATER_BUCKET));
            inventory(world, DROP).setItem(0, new ItemStack(Items.BRICK, 2));
            books = world.getBlockEntity(SHELF).getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
            reader = EngineStorageReplay.visitor(world, DESK);
            var book = book();
            if (!LecternBlock.tryPlaceBook(reader, world, DESK, world.getBlockState(DESK), book) || !book.isEmpty())
                throw new AssertionError("lectern placement");
            menu = (LecternMenu) ((LecternBlockEntity) world.getBlockEntity(DESK)).createMenu(22, reader.getInventory(), reader);
        }
        if (turn == 12 || turn == 20) {
            int slot = turn == 12 ? 4 : 1;
            if (!books.insertItem(slot, new ItemStack(Items.BOOK), true).isEmpty() || !books.getStackInSlot(slot).isEmpty()
                    || !books.insertItem(slot, new ItemStack(Items.BOOK), false).isEmpty()) throw new AssertionError("book " + slot);
            if (!menu.clickMenuButton(reader, 2) || !world.getBlockState(DESK).getValue(LecternBlock.POWERED))
                throw new AssertionError("page change");
        }
        if (turn == 28) {
            world.setBlockAndUpdate(DIODE, world.getBlockState(DIODE).setValue(ComparatorBlock.MODE, ComparatorMode.SUBTRACT));
            world.setBlockAndUpdate(DIODE.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            if (!menu.clickMenuButton(reader, 3) || world.getBlockState(DESK).getValue(LecternBlock.HAS_BOOK)
                    || reader.getInventory().items.stream().noneMatch(stack -> stack.is(Items.WRITTEN_BOOK)))
                throw new AssertionError("take book");
            menu.removed(reader);
        }
        if (turn == 36) world.setBlockAndUpdate(DIODE.north(), Blocks.AIR.defaultBlockState());
        if (turn == 44 && !books.extractItem(4, 1, false).is(Items.BOOK)) throw new AssertionError("take shelf book");
        if (turn == 12 || turn == 28 || turn == 36 || turn == 42) {
            var power = turn == 12 || turn == 36 ? Blocks.REDSTONE_BLOCK : Blocks.AIR;
            for (var pos : List.of(WATER, DROP)) world.setBlockAndUpdate(pos.west(), power.defaultBlockState());
        }
    }

    private static Container inventory(ServerLevel world, BlockPos pos) { return (Container) world.getBlockEntity(pos); }

    void after(ServerLevel world, int turn, boolean enabled) {
        if (turn > 52) return;
        var sample = new Sample(world.getBlockState(SHELF).getAnalogOutputSignal(world, SHELF),
                ((ComparatorBlockEntity) world.getBlockEntity(DIODE)).getOutputSignal(), world.getBlockState(DIODE).getValue(ComparatorBlock.POWERED),
                world.getBlockState(DESK).getAnalogOutputSignal(world, DESK), world.getBlockState(DESK).getValue(LecternBlock.POWERED),
                world.getBlockState(WATER.east()).is(Blocks.WATER), inventory(world, WATER).getItem(0).is(Items.BUCKET),
                world.getBlockState(DROP).getValue(DispenserBlock.TRIGGERED), inventory(world, DROP).countItem(Items.BRICK),
                inventory(world, DROP.east()).countItem(Items.BRICK));
        if (!enabled) original.add(sample);
        else if (!original.get(turn - 1).equals(sample)) throw new AssertionError("signal turn " + turn + " " + original.get(turn - 1) + " vs " + sample);
        boolean correct = switch (turn) {
            case 16 -> sample.output == 5 && sample.powered && sample.page == 8 && !sample.pulse;
            case 25 -> sample.output == 2 && sample.page == 15 && !sample.pulse && sample.water && sample.bucket
                    && sample.items == 1 && sample.received == 1 && sample.triggered;
            case 33 -> sample.output == 0 && !sample.powered && !sample.triggered;
            case 41 -> sample.output == 2 && !sample.water && !sample.bucket && sample.items == 0 && sample.received == 2;
            case 52 -> sample.books == 5 && sample.output == 5 && !sample.triggered
                    && !world.getBlockState(SHELF).getValue(ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.get(4))
                    && world.getBlockState(SHELF).getValue(ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.get(1));
            default -> true;
        };
        if (!correct) throw new AssertionError("signal outcome turn " + turn + " " + sample);
    }
}
