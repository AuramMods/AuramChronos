package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import net.minecraft.nbt.CompoundTag;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class ChronosControlsTest {
    @Test public void playersSeeOnlyThreeActions() {
        var root = ChronosCommands.controls().build();
        assertEquals("chronos", root.getName());
        assertNotNull(root.getCommand());
        assertEquals(Set.of("on", "off", "workers"), root.getChildren().stream()
                .map(child -> child.getName()).collect(Collectors.toSet()));
        for (var child : root.getChildren()) assertNotNull(child.getCommand());
        var count = (ArgumentCommandNode<?, ?>) root.getChild("workers").getChild("count");
        assertEquals(IntegerArgumentType.integer(0, 32), count.getType());
        assertNotNull(count.getCommand());
    }

    @Test public void choicesSurviveReloadAndStayInTheirOwnWorld() {
        var world = new ChronosPreferences();
        assertFalse(world.isDirty());
        assertTrue(world.save(new CompoundTag()).isEmpty());
        world.workers(0);
        assertFalse(world.save(new CompoundTag()).contains("enabled"));
        world.enabled(true);
        assertTrue(world.isDirty());
        var loaded = ChronosPreferences.load(world.save(new CompoundTag()));
        assertTrue(loaded.enabled());
        assertEquals(0, loaded.workers());
        loaded.enabled(true);
        loaded.workers(0);
        assertFalse(loaded.isDirty());
        loaded.enabled(false);
        loaded.workers(32);
        var stopped = ChronosPreferences.load(loaded.save(new CompoundTag()));
        assertFalse(stopped.enabled());
        assertEquals(32, stopped.workers());
        assertTrue(world.enabled());
        assertEquals(0, world.workers());
        assertThrows(IllegalArgumentException.class, () -> stopped.workers(-1));
        assertThrows(IllegalArgumentException.class, () -> stopped.workers(33));
    }

    @Test public void handoffRestoresNativeListAndKeepsLiveTickersExactlyOnce() {
        var host = new ArrayList<>(List.of("machine", "neighbor", "removed"));
        var order = new EventOrder<String>();
        assertSame(host, order.select(host, false));
        assertSame(order, order.select(host, true));
        assertSame(order, order.select(order, true));
        var pass = order.dispatch(chunk -> true);
        assertEquals("machine", pass.next());
        var sleep = order.schedule(1, Interval.Rest.UNTIL_INPUT);
        assertEquals("neighbor", pass.next());
        assertEquals("removed", pass.next());
        pass.remove();
        assertFalse(pass.hasNext());
        order.add("added");
        assertSame(host, order.select(order, false));
        assertFalse(sleep.pending());
        assertEquals(List.of("machine", "neighbor", "added"), host);
        assertTrue(order.isEmpty());
        host.add("later");
        order.select(host, true);
        var next = new ArrayList<String>();
        order.dispatch(chunk -> true).forEachRemaining(next::add);
        assertEquals(List.of("machine", "neighbor", "added", "later"), next);
    }
}
