package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.smoke.mixin.ChronosTickerAccess;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.EnchantmentTableBlockEntity;
import net.minecraft.world.level.block.entity.JigsawBlockEntity;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class EngineStorageReplay {
    private record Saved(BlockEntity live, CompoundTag tag) {}
    private static final BlockPos TABLE = new BlockPos(345, 87, 26);
    private final List<Saved> saved = new ArrayList<>();
    private FakePlayer player;
    private int crafts;

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            saved.clear();
            int index = 0;
            var types = List.of(BlockEntityType.BANNER, BlockEntityType.BED, BlockEntityType.JIGSAW,
                    BlockEntityType.STRUCTURE_BLOCK, BlockEntityType.DECORATED_POT, BlockEntityType.ENCHANTING_TABLE,
                    BlockEntityType.END_PORTAL);
            for (var block : BuiltInRegistries.BLOCK) {
                if (!BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft")) continue;
                var state = block.defaultBlockState();
                var type = types.stream().filter(candidate -> candidate.isValid(block.defaultBlockState())).findFirst().orElse(null);
                boolean lantern = block == Blocks.LANTERN || block == Blocks.SOUL_LANTERN;
                boolean anvil = block == Blocks.ANVIL || block == Blocks.CHIPPED_ANVIL || block == Blocks.DAMAGED_ANVIL;
                if (type == null && !lantern && !anvil) continue;
                var pos = new BlockPos(321 + 3 * (index % 10), 87, 2 + 4 * (index / 10));
                index++;
                world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                world.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 18);
                if (lantern) {
                    world.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), 18);
                    world.setBlock(pos, state, 18);
                    verifyNoTile(world, pos);
                    world.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                    state = state.setValue(LanternBlock.HANGING, true);
                }
                if (type == BlockEntityType.BANNER) world.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), 18);
                if (type == BlockEntityType.BED) {
                    state = state.setValue(BedBlock.FACING, Direction.SOUTH);
                    world.setBlock(pos.south(), Blocks.AIR.defaultBlockState(), 18);
                    world.setBlock(pos.south().below(), Blocks.STONE.defaultBlockState(), 18);
                    world.setBlock(pos.south(), state.setValue(BedBlock.PART, BedPart.HEAD), 18);
                }
                world.setBlock(pos, state, 18);
                if (type == null && !state.hasBlockEntity()) {
                    verifyNoTile(world, pos);
                    continue;
                }
                var live = world.getBlockEntity(pos);
                if (live == null || type != null && live.getType() != type) throw new AssertionError("Missing " + state + ": " + live);
                check(world, live, witness);
                if (type == BlockEntityType.BED) check(world, world.getBlockEntity(pos.south()), witness);
            }
        }
        if (turn == 12) craft(world, witness);
    }

    private void check(ServerLevel world, BlockEntity live, EngineWitness witness) {
        var name = Component.literal("Chronos storage");
        String action;
        if (live instanceof BannerBlockEntity banner) {
            banner.setCustomName(name);
            banner.load(banner.saveWithoutMetadata());
            action = "custom name";
        } else if (live instanceof BedBlockEntity bed) {
            if (bed.getColor() != ((BedBlock) bed.getBlockState().getBlock()).getColor()) throw new AssertionError("bed color");
            action = "both halves and color";
        } else if (live instanceof DecoratedPotBlockEntity pot) {
            if (pot instanceof NoTicker.Fixture) throw new AssertionError("fixture is not a pot probe");
            var sherds = new DecoratedPotBlockEntity.Decorations(Items.ANGLER_POTTERY_SHERD, Items.BRICK,
                    Items.BREWER_POTTERY_SHERD, Items.HEART_POTTERY_SHERD);
            pot.load(sherds.save(pot.saveWithoutMetadata()));
            if (!sherds.equals(pot.getDecorations())) throw new AssertionError("pot decorations");
            action = "ordered sherds";
        } else if (live instanceof JigsawBlockEntity jigsaw) {
            jigsaw.setFinalState("minecraft:stone");
            action = "final state";
        } else if (live instanceof StructureBlockEntity structure) {
            structure.setMetaData("chronos");
            structure.setSeed(718);
            action = "metadata and seed";
        } else if (live instanceof EnchantmentTableBlockEntity table) {
            table.setCustomName(name);
            var menu = table.getBlockState().getMenuProvider(world, table.getBlockPos());
            var visitor = visitor(world, table.getBlockPos());
            var opened = menu.createMenu(43, visitor.getInventory(), visitor);
            if (opened == null || !opened.stillValid(visitor)) throw new AssertionError("enchantment menu");
            opened.removed(visitor);
            action = "menu and client-only book";
        } else if (live.getType() == BlockEntityType.END_PORTAL) {
            var pos = live.getBlockPos();
            var traveler = new ArmorStand(world, pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5) {
                int crossings;
                @Override public Entity changeDimension(ServerLevel destination) {
                    if (destination.dimension() != Level.END) throw new AssertionError("portal destination");
                    crossings++;
                    return this;
                }
            };
            live.getBlockState().entityInside(world, pos, traveler);
            if (traveler.crossings != 0) throw new AssertionError("outside portal");
            traveler.setPos(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
            live.getBlockState().entityInside(world, pos, traveler);
            if (traveler.crossings != 1) throw new AssertionError("inside portal");
            action = "block contact selects End only inside portal";
        } else action = live.getBlockState().getBlock() instanceof LanternBlock ? "hanging only" : "supported anvil";
        witness.storage(live, this, action, "no bound slot", "native round trip");
        var tag = live.saveWithFullMetadata();
        var restored = BlockEntity.loadStatic(live.getBlockPos(), live.getBlockState(), tag.copy());
        if (restored == null || restored.getType() != live.getType() || !restored.saveWithFullMetadata().equals(tag))
            throw new AssertionError("storage round trip " + live + " " + tag);
        saved.add(new Saved(live, tag));
    }

    private static void verifyNoTile(ServerLevel world, BlockPos pos) {
        if (world.getBlockState(pos).hasBlockEntity() || world.getBlockEntity(pos) != null
                || ((ChronosTickerAccess) world.getChunkAt(pos)).chronosSmoke$tickers().containsKey(pos))
            throw new AssertionError("Unexpected tile at " + world.getBlockState(pos));
    }

    private static FakePlayer visitor(ServerLevel world, BlockPos pos) {
        var visitor = new FakePlayer(world, new GameProfile(new UUID(0, 837), "ChronosMenus"));
        visitor.setPos(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5);
        return visitor;
    }

    @SubscribeEvent public void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() == player && event.getCrafting().is(Items.STICK)) crafts++;
    }

    private void craft(ServerLevel world, EngineWitness witness) {
        world.setBlock(TABLE, Blocks.CRAFTING_TABLE.defaultBlockState(), 18);
        verifyNoTile(world, TABLE);
        player = visitor(world, TABLE);
        var provider = world.getBlockState(TABLE).getMenuProvider(world, TABLE);
        var menu = (CraftingMenu) provider.createMenu(42, player.getInventory(), player);
        if (!menu.stillValid(player)) throw new AssertionError("crafting menu");
        player.containerMenu = menu;
        crafts = 0;
        MinecraftForge.EVENT_BUS.register(this);
        try {
            menu.getSlot(1).set(new ItemStack(Items.OAK_PLANKS, 2));
            menu.getSlot(4).set(new ItemStack(Items.OAK_PLANKS, 2));
            var result = menu.getSlot(0).getItem().copy();
            if (!result.is(Items.STICK)) throw new AssertionError("stick recipe: " + result);
            menu.clicked(0, 0, ClickType.PICKUP, player);
            if (!ItemStack.matches(result, menu.getCarried()) || menu.getSlot(1).getItem().getCount() != 1
                    || menu.getSlot(4).getItem().getCount() != 1) throw new AssertionError("craft pickup");
            menu.setCarried(ItemStack.EMPTY);
            menu.clicked(0, 0, ClickType.QUICK_MOVE, player);
            if (crafts != 2 || player.getInventory().countItem(Items.STICK) != result.getCount() || menu.getSlot(0).hasItem()
                    || menu.getSlot(1).hasItem() || menu.getSlot(4).hasItem()) throw new AssertionError("craft quick move " + crafts);
            var counts = witness.menu("minecraft:crafting_table", this, "no tile", "pickup", "quick move", "Forge craft callbacks");
            counts.effects.put("crafts", crafts);
            counts.effects.put("sticks", result.getCount() * crafts);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(this);
            menu.removed(player);
            player.containerMenu = player.inventoryMenu;
        }
        world.setBlock(TABLE, Blocks.AIR.defaultBlockState(), 18);
        if (menu.stillValid(player)) throw new AssertionError("crafting menu outlived table");
    }

    void after(int turn) {
        if (turn != 404) return;
        for (var sample : saved) {
            EngineWitness.verifyUnticked(sample.live);
            if (!sample.live.saveWithFullMetadata().equals(sample.tag)
                    || sample.live instanceof EnchantmentTableBlockEntity table && table.time != 0)
                throw new AssertionError("unexpected storage mutation " + sample.live.getBlockState());
        }
    }
}
