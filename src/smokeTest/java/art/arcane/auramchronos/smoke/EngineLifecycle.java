package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraftforge.fml.ModList;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

final class EngineLifecycle {
    static final BlockPos OVEN = new BlockPos(329, 226, 8);
    static final BlockPos CENTRIFUGE = OVEN.west(2);
    static final BlockPos DESK = OVEN.west(), TABLE = OVEN.east(), STAND = OVEN.south(2);
    record Request(int round, BlockPos pos) {}
    static volatile Request menuRequest, menuObserved, recipeReady, platformReady;
    static volatile String clientGrid;
    private static final Path PASS = Path.of("chronos-pass.txt"), REOPEN = Path.of("chronos-reopen.txt");
    private final boolean second = Files.exists(REOPEN);
    private final boolean restart = System.getProperty("lab.verifyEngine") != null;
    private final boolean integrated;
    private EngineChunkReplay chunk;
    private CompletableFuture<Void> reload;
    private CompletableFuture<Optional<CompoundTag>> stored;
    private CompoundTag expected;
    private long generation, reloadStart;
    private int step;
    private int sticksBefore, sticksExpected;
    private long pulsesBefore;
    private boolean sawPower, positioned;
    private final EngineModLifecycle factory = factory(CENTRIFUGE);

    static EngineModLifecycle factory(BlockPos pos) {
        return ModList.get().isLoaded("thermal_expansion") && ModList.get().isLoaded("ae2") ? new EngineModLifecycle(pos) : null;
    }

    EngineLifecycle(ServerLevel world) throws IOException {
        var server = world.getServer();
        integrated = !server.isDedicatedServer();
        if (!integrated && !restart) chunk = new EngineChunkReplay();
        var area = new ChunkPos(OVEN);
        if (restart) stored = world.getChunkSource().chunkMap.read(area);
        world.setChunkForced(area.x, area.z, true);
        world.getChunkAt(OVEN);
        if (restart) {
            if (MachineEngine.INSTALLED || Chronos.current(world, Chronos.Site.PRODUCTION) != null)
                throw new AssertionError("Engine present on disabled restart");
            expected = NbtIo.read(Path.of(System.getProperty("lab.verifyEngine")).toFile());
            var actual = checkpoint(world);
            for (var name : expected.getAllKeys()) {
                if (name.equals("export")) continue;
                var saved = expected.getCompound(name);
                var pos = BlockEntity.getPosFromTag(saved);
                var host = BlockEntity.loadStatic(pos, world.getBlockState(pos), saved.copy());
                if (host == null) throw new AssertionError("Host could not load " + name);
                var restored = host.saveWithFullMetadata();
                if (!restored.equals(actual.get(name)))
                    throw new AssertionError("Host reload mismatch for " + name + ": " + restored + " vs " + actual.get(name));
            }
            NoTicker.before(world, 1, false);
        } else {
            if (Chronos.current(world, Chronos.Site.PRODUCTION) == null) throw new AssertionError("Engine missing");
            if (integrated && (world.getBlockEntity(OVEN) != null || MachineEngine.status(world).containsKey("production.accepted")))
                throw new AssertionError("Unexpected prior world state");
            if (second && MachineEngine.status(world).get("workers") != Integer.getInteger("auramchronos.workers", Math.max(1, Runtime.getRuntime().availableProcessors() / 2)).longValue())
                throw new AssertionError("Prior worker settings survived world switch");
        }
    }

    private void verifyDisk(CompoundTag chunk) {
        var records = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        for (var name : expected.getAllKeys()) {
            var saved = expected.getCompound(name);
            var pos = BlockEntity.getPosFromTag(saved);
            var matches = records.stream().map(CompoundTag.class::cast)
                    .filter(tag -> pos.equals(BlockEntity.getPosFromTag(tag))).toList();
            if (matches.size() != 1) throw new AssertionError("Expected one " + name + " at " + pos);
            var record = matches.get(0).copy();
            record.remove("keepPacked");
            if (!record.equals(saved)) throw new AssertionError("Disk mismatch for " + name + ": " + saved + " vs " + record);
        }
    }

    private CompoundTag checkpoint(ServerLevel world) {
        var tag = new CompoundTag();
        tag.put("oven", world.getBlockEntity(OVEN).saveWithFullMetadata());
        tag.put("playback", world.getBlockEntity(EnginePlaybackReplay.POS).saveWithFullMetadata());
        tag.put("brewing", world.getBlockEntity(new BlockPos(325, 225, 8)).saveWithFullMetadata());
        if (ModList.get().isLoaded("thermal_expansion"))
            tag.put("thermal", world.getBlockEntity(new BlockPos(320, 232, 3)).saveWithFullMetadata());
        if (factory != null) factory.checkpoint(world, tag);
        return tag;
    }

    private static void place(ServerLevel world) {
        world.setBlockAndUpdate(OVEN, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(OVEN, Blocks.FURNACE.defaultBlockState());
        var oven = (AbstractFurnaceBlockEntity) world.getBlockEntity(OVEN);
        oven.setItem(0, new ItemStack(Items.IRON_ORE, 10));
        oven.setItem(1, new ItemStack(Items.COAL, 2));
    }

    private static void position(ServerLevel world, ServerPlayer player) {
        player.setGameMode(GameType.CREATIVE);
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.teleportTo(world, STAND.getX() + .5, STAND.getY(), STAND.getZ() + .5, 180, 25);
    }

    private boolean menus(ServerLevel world) {
        var player = world.players().get(0);
        int round = second ? 2 : 1;
        if (step == 20) {
            world.setBlockAndUpdate(DESK, Blocks.LECTERN.defaultBlockState());
            if (!LecternBlock.tryPlaceBook(player, world, DESK, world.getBlockState(DESK), EngineSignalReplay.book()))
                throw new AssertionError("book placement");
            world.setBlockAndUpdate(TABLE, Blocks.CRAFTING_TABLE.defaultBlockState());
            EngineStorageReplay.verifyNoTile(world, TABLE);
            menuRequest = new Request(round, OVEN);
        }
        var request = menuRequest;
        if (!positioned && platformReady == request) {
            positioned = true;
            if (!player.blockPosition().equals(STAND)) position(world, player);
        }
        if (step > 600) throw new AssertionError("menu timeout: " + request + ", player " + player.position()
                + ", platform=" + positioned + ", client " + menuObserved + "/" + clientGrid
                + ", server " + player.containerMenu + "/" + player.containerMenu.getItems()
                + ", sticks=" + player.getInventory().countItem(Items.STICK) + ", expected=" + (sticksBefore + sticksExpected));
        if (request.pos.equals(DESK)) sawPower |= world.getBlockState(DESK).getValue(LecternBlock.POWERED);
        if (request.pos.equals(TABLE) && sticksExpected == 0 && player.containerMenu instanceof CraftingMenu menu
                && menu.getSlot(1).getItem().is(Items.OAK_PLANKS) && menu.getSlot(4).getItem().is(Items.OAK_PLANKS)) {
            var recipe = menu.getSlot(0).getItem();
            if (!recipe.is(Items.STICK)) throw new AssertionError("server recipe " + recipe);
            sticksExpected = recipe.getCount();
            recipeReady = request;
        }
        if (menuObserved != request || player.containerMenu != player.inventoryMenu) return false;
        if (request.pos.equals(OVEN)) {
            pulsesBefore = MachineEngine.status(world).getOrDefault("event.page-pulse", 0L);
            menuRequest = new Request(round, DESK);
        } else if (request.pos.equals(DESK)) {
            if (world.getBlockState(DESK).getValue(LecternBlock.POWERED)) return false;
            if (!sawPower || ((LecternBlockEntity) world.getBlockEntity(DESK)).getPage() != 1
                    || MachineEngine.status(world).getOrDefault("event.page-pulse", 0L) != pulsesBefore + 2)
                throw new AssertionError("server page or pulse mismatch: " + MachineEngine.status(world));
            sticksBefore = player.getInventory().countItem(Items.STICK);
            player.getInventory().setItem(7, new ItemStack(Items.OAK_PLANKS));
            player.getInventory().setItem(8, new ItemStack(Items.OAK_PLANKS));
            player.inventoryMenu.broadcastChanges();
            menuRequest = new Request(round, TABLE);
        } else {
            if (sticksExpected == 0 || player.getInventory().countItem(Items.STICK) != sticksBefore + sticksExpected)
                throw new AssertionError("server did not receive exactly one craft");
            if (factory != null && request.pos.equals(TABLE)) {
                menuRequest = new Request(round, CENTRIFUGE);
                return false;
            }
            return true;
        }
        return false;
    }

    void after(ServerLevel world) throws IOException {
        var server = world.getServer();
        if (integrated) {
            if (server.getPlayerList().getPlayers().isEmpty() || Files.exists(PASS) || !second && Files.exists(REOPEN)) return;
            if (world.players().isEmpty()) {
                ChronosLab.participant(server);
                return;
            }
        }
        world.resetEmptyTime();
        if (!world.shouldTickBlocksAt(OVEN) || !world.areEntitiesLoaded(ChunkPos.asLong(OVEN))) return;
        if (restart) {
            if (step == 0) {
                int current = world.getBlockEntity(OVEN).saveWithoutMetadata().getInt("CookTime");
                if (current == 40) return;
                if (current != 41) throw new AssertionError("Host did not resume saved progress: " + current);
                if (factory != null) factory.restarted(world, expected);
                NoTicker.verifyInline();
                step++;
            }
            if (!stored.isDone()) return;
            verifyDisk(stored.getNow(Optional.empty()).orElseThrow());
            Files.writeString(PASS, "Disk NBT and native reload matched; host resumed at 41, authored step inline, engine absent.\n");
            server.halt(false);
            return;
        }
        if (chunk != null) {
            if (!chunk.finished(world)) return;
            chunk = null;
        }
        if (reload != null) {
            if (!reload.isDone()) return;
            reload.getNow(null);
            if (MachineEngine.status(world).get("generation") <= generation) throw new AssertionError("Missing reload generation");
            if (factory != null) factory.reloaded(world, world.getGameTime() - reloadStart);
            reload = null;
            step = 0;
        }
        if (step == 0) {
            place(world);
            if (factory != null) factory.place(world);
            if (integrated) {
                world.setBlockAndUpdate(STAND.below(), Blocks.STONE.defaultBlockState());
                position(world, world.players().get(0));
            }
        }
        var oven = (AbstractFurnaceBlockEntity) world.getBlockEntity(OVEN);
        if (factory != null) factory.handoff(world, step);
        if (!integrated && generation == 0 && step == (factory == null ? 6 : 15)) {
            generation = MachineEngine.status(world).get("generation");
            reloadStart = world.getGameTime();
            reload = server.reloadResources(server.getPackRepository().getSelectedIds());
            return;
        }
        if (factory != null && (step == 2 || step == 5)) ChronosLab.commands(server,
                "family thermal-process " + (step == 5), "family grid-automation " + (step == 5), "family grid-charge " + (step == 5));
        if (step == 2) ChronosLab.commands(server, "inspect 20 0", "workers 0", "family smelting false");
        if (step == 5) ChronosLab.commands(server, "family smelting true", "workers 1");
        if (step == 9) ChronosLab.commands(server, "workers 3", "off");
        if (step == 12) ChronosLab.commands(server, "on");
        if (step == 16) ChronosLab.commands(server, "jobs 128", "reset");
        if (step > 2 && step < 5 || step > 9 && step < 12 || step == 8 || step == 15 || step == 40) {
            boolean owned = ((MachineEngine.Access) oven).auramchronos$interval() != null;
            boolean expected = step == 8 || step >= 15;
            int progress = oven.saveWithoutMetadata().getInt("CookTime");
            if (progress != step || owned != expected) throw new AssertionError("Turn " + step + ": " + progress + "/" + owned);
            if (step == 15 && MachineEngine.status(world).get("workers") != 3L) throw new AssertionError("Lost worker limit");
        }
        boolean menusDone = integrated && step >= 20 && menus(world);
        if (step++ < 40) return;
        if (integrated) {
            if (!menusDone) return;
            Chronos.current(world, Chronos.Site.PRODUCTION).export(Path.of("engine-world-" + menuRequest.round + ".json"));
        }
        world.getChunkAt(OVEN).setUnsaved(true);
        server.saveEverything(true, true, true);
        if (integrated) {
            if (second) ChronosLab.commands(server, "off");
            Files.writeString(second ? PASS : REOPEN, second ? "Two worlds: furnace progress, lectern page pulse, crafting quick move and toggles passed.\n" : "change world");
        } else {
            NbtIo.write(checkpoint(world), Path.of("engine-checkpoint.nbt").toFile());
            Files.writeString(PASS, Files.readString(Path.of("engine-visits.txt")) + "Playback unload, 25 absent and 24 resumed turns, resource reload, family handoff, 0/1/3 workers and save passed.\n");
            server.halt(false);
        }
    }
}
