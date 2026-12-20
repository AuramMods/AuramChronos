package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fml.ModList;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

final class EngineLifecycle {
    static final BlockPos OVEN = new BlockPos(329, 226, 8);
    static volatile int menuRequest, menuObserved;
    private static final Path PASS = Path.of("chronos-pass.txt"), REOPEN = Path.of("chronos-reopen.txt");
    private final boolean second = Files.exists(REOPEN);
    private final boolean restart = System.getProperty("lab.verifyEngine") != null;
    private final boolean integrated;
    private CompletableFuture<Void> reload;
    private CompletableFuture<Optional<CompoundTag>> stored;
    private CompoundTag expected;
    private long generation;
    private int step;

    EngineLifecycle(ServerLevel world) throws IOException {
        var server = world.getServer();
        integrated = !server.isDedicatedServer();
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
            if (second && MachineEngine.status(world).get("workers") != Integer.getInteger("auramchronos.workers", 4).longValue())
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

    private static CompoundTag checkpoint(ServerLevel world) {
        var tag = new CompoundTag();
        tag.put("oven", world.getBlockEntity(OVEN).saveWithFullMetadata());
        tag.put("brewing", world.getBlockEntity(new BlockPos(325, 225, 8)).saveWithFullMetadata());
        if (ModList.get().isLoaded("thermal_expansion"))
            tag.put("thermal", world.getBlockEntity(new BlockPos(320, 232, 3)).saveWithFullMetadata());
        return tag;
    }

    private static void place(ServerLevel world) {
        world.setBlockAndUpdate(OVEN, Blocks.AIR.defaultBlockState());
        world.setBlockAndUpdate(OVEN, Blocks.FURNACE.defaultBlockState());
        var oven = (AbstractFurnaceBlockEntity) world.getBlockEntity(OVEN);
        oven.setItem(0, new ItemStack(Items.IRON_ORE, 10));
        oven.setItem(1, new ItemStack(Items.COAL, 2));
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
                NoTicker.verifyInline();
                step++;
            }
            if (!stored.isDone()) return;
            verifyDisk(stored.getNow(Optional.empty()).orElseThrow());
            Files.writeString(PASS, "Disk NBT and native reload matched; host resumed at 41, authored step inline, engine absent.\n");
            server.halt(false);
            return;
        }
        if (reload != null) {
            if (!reload.isDone()) return;
            reload.getNow(null);
            if (MachineEngine.status(world).get("generation") <= generation) throw new AssertionError("Missing reload generation");
            reload = null;
            step = 0;
        }
        if (step == 0) {
            place(world);
            if (integrated) {
                var stand = OVEN.south(2);
                world.setBlockAndUpdate(stand.below(), Blocks.STONE.defaultBlockState());
                world.players().get(0).teleportTo(world, stand.getX() + .5, stand.getY(), stand.getZ() + .5, 180, 25);
            }
        }
        var oven = (AbstractFurnaceBlockEntity) world.getBlockEntity(OVEN);
        if (!integrated && generation == 0 && step == 6) {
            generation = MachineEngine.status(world).get("generation");
            reload = server.reloadResources(server.getPackRepository().getSelectedIds());
            return;
        }
        if (step == 2) ChronosLab.commands(server, "inspect 20 0", "workers 0", "family smelting false");
        if (step == 5) ChronosLab.commands(server, "family smelting true", "workers 1");
        if (step == 9) ChronosLab.commands(server, "workers 3", "off");
        if (step == 12) ChronosLab.commands(server, "engine true");
        if (step == 16) ChronosLab.commands(server, "jobs 128", "reset");
        if (step > 2 && step < 5 || step > 9 && step < 12 || step == 8 || step == 15 || step == 40) {
            boolean owned = ((MachineEngine.Access) oven).auramchronos$interval() != null;
            boolean expected = step == 8 || step >= 15;
            int progress = oven.saveWithoutMetadata().getInt("CookTime");
            if (progress != step || owned != expected) throw new AssertionError("Turn " + step + ": " + progress + "/" + owned);
            if (step == 15 && MachineEngine.status(world).get("workers") != 3L) throw new AssertionError("Lost worker limit");
        }
        if (integrated && step == 20) menuRequest = second ? 2 : 1;
        if (step++ < 40) return;
        if (integrated) {
            if (step > 400) throw new AssertionError("Client did not observe a live furnace: " + menuRequest + "/" + menuObserved);
            if (menuObserved != menuRequest || world.players().get(0).containerMenu instanceof net.minecraft.world.inventory.AbstractFurnaceMenu) return;
            Chronos.current(world, Chronos.Site.PRODUCTION).export(Path.of("engine-world-" + menuRequest + ".json"));
        }
        server.saveEverything(true, true, true);
        if (integrated) {
            if (second) ChronosLab.commands(server, "off");
            Files.writeString(second ? PASS : REOPEN, second ? "Two independent worlds, live client menu progress, toggles and shutdown passed.\n" : "change world");
        } else {
            NbtIo.write(checkpoint(world), Path.of("engine-checkpoint.nbt").toFile());
            Files.writeString(PASS, Files.readString(Path.of("engine-visits.txt")) + "Reload, family handoff, 0/1/3 workers and save passed.\n");
            server.halt(false);
        }
    }
}
