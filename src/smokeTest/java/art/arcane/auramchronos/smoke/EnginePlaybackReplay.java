package art.arcane.auramchronos.smoke;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.RecordItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;

import java.util.ArrayList;
import java.util.List;

final class EnginePlaybackReplay {
    private static final BlockPos POS = new BlockPos(322, 260, 3);
    private final List<String> reference = new ArrayList<>();
    private JukeboxBlockEntity deck;
    private int visits, bodies, pulses, stops, dormant;

    void visit(BlockEntity owner, boolean body) {
        if (owner != deck) return;
        if (body) bodies++;
        else visits++;
    }

    void event(BlockEntity owner, boolean pulse) {
        if (owner != deck) return;
        if (pulse) pulses++;
        else stops++;
    }

    void before(ServerLevel world, int turn, EngineWitness witness) {
        if (turn == 1) {
            world.setBlockAndUpdate(POS, Blocks.AIR.defaultBlockState());
            world.setBlockAndUpdate(POS, Blocks.JUKEBOX.defaultBlockState());
            deck = (JukeboxBlockEntity) world.getBlockEntity(POS);
            witness.watch(deck, this, "idle", "playback", "stop", "restart", "eject", "save");
            visits = bodies = pulses = stops = 0;
        }
        if (turn == 4 || turn == 300) deck.setItem(0, new ItemStack(Items.MUSIC_DISC_13));
        if (turn == 45) {
            var saved = deck.saveWithoutMetadata();
            long end = saved.getLong("TickCount") + 15;
            saved.putLong("RecordStartTick", end - ((RecordItem) Items.MUSIC_DISC_13).getLengthInTicks() - 20);
            deck.load(saved);
        }
        if (turn == 201) deck.startPlaying();
        if (turn == 252) deck.removeItem(0, 1);
    }

    void after(int turn, boolean enabled) {
        if (turn == 62) dormant = visits;
        if (enabled && turn == 200 && dormant != visits) throw new AssertionError("Stopped deck still polled");
        String state = deck.isRecordPlaying() + ":" + deck.getBlockState() + ":" + pulses + ":" + stops;
        if (turn % 17 == 0 || turn == 60 || turn == 200 || turn == 201 || turn == 252 || turn == 404)
            state += ":" + deck.saveWithFullMetadata();
        if (!enabled) reference.add(state);
        else if (!reference.get(turn - 1).equals(state)) throw new AssertionError("Jukebox " + turn + ": "
                + reference.get(turn - 1) + " vs " + state);
        if (turn == 404 && (stops != 2 || pulses < 8 || (enabled ? bodies != 0 || visits > 36 : bodies < 340)))
            throw new AssertionError(counts());
    }

    String counts() { return " jukebox=" + visits + " recordBodies=" + bodies + " pulses=" + pulses + " stops=" + stops; }
}
