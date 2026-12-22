package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.MachineEngine;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;

final class EngineChunkReplay {
    private static final BlockPos POS = new BlockPos(840, 275, 8);
    private static final ChunkPos AREA = new ChunkPos(POS);
    private JukeboxBlockEntity original, restored;
    private CompoundTag saved;
    private int turns, playing, absent, resumed;
    private boolean released;
    private final EngineModLifecycle factory = EngineLifecycle.factory(POS.west(2));

    boolean finished(ServerLevel world) {
        if (++turns > 600) throw new AssertionError("chunk lifecycle timed out: released=" + released
                + ", absent=" + absent + ", resumed=" + resumed);
        if (original == null) {
            world.setChunkForced(AREA.x, AREA.z, true);
            world.setBlockAndUpdate(POS, Blocks.JUKEBOX.defaultBlockState());
            original = (JukeboxBlockEntity) world.getBlockEntity(POS);
            original.setItem(0, new ItemStack(Items.MUSIC_DISC_13));
            if (factory != null) factory.place(world);
            return false;
        }
        var access = (MachineEngine.Access) original;
        if (!released) {
            if (access.auramchronos$interval() == null || ++playing < (factory == null ? 6 : 12)) return false;
            world.getChunkAt(POS).setUnsaved(true);
            world.setChunkForced(AREA.x, AREA.z, false);
            released = true;
            return false;
        }
        if (restored == null) {
            if (!original.isRemoved() || world.getChunkSource().getChunkNow(AREA.x, AREA.z) != null) return false;
            if (access.auramchronos$interval() != null) throw new AssertionError("stale playback interval");
            if (saved == null) {
                if (factory != null) factory.unloaded();
                saved = original.saveWithoutMetadata();
                if (saved.getLong("TickCount") < playing) throw new AssertionError("lost playback before unload: " + saved);
            }
            if (++absent < 25) return false;
            world.setChunkForced(AREA.x, AREA.z, true);
            restored = (JukeboxBlockEntity) world.getBlockEntity(POS);
            if (factory != null) factory.restored(world);
            if (restored == null || restored == original || !restored.isRecordPlaying() || !saved.equals(restored.saveWithoutMetadata()))
                throw new AssertionError("unloaded playback changed: " + saved + " vs "
                        + (restored == null ? null : restored.saveWithoutMetadata()));
            return false;
        }
        long elapsed = restored.saveWithoutMetadata().getLong("TickCount") - saved.getLong("TickCount");
        if (resumed == 0 && elapsed == 0) return false;
        if (elapsed != ++resumed || !saved.equals(original.saveWithoutMetadata()))
            throw new AssertionError("resumed playback advanced " + elapsed + " in " + resumed + " turns");
        if (resumed < 24) return false;
        if (factory != null) factory.resumed(world);
        world.setChunkForced(AREA.x, AREA.z, false);
        return true;
    }
}
