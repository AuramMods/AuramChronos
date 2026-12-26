package art.arcane.auramchronos;

import art.arcane.auramchronos.Selectors.Needs;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

public class SelectorsTest {
    @Test public void keepsOnlyWhatAnEntityMustHave() {
        var needs = Needs.NOTHING.with("type", "armor_stand").with("tag", " gun_bullet ").with("tag", "!spent").with("tag", "").with("tag", "! spaced").with("tag", "fresh")
                .with("distance", "..5").with("nbt", "{Tags:[\"other\"],a:1}");
        assertEquals(List.of("gun_bullet", "fresh"), needs.tags());
        assertEquals(List.of(), needs.scores());
    }

    @Test public void readsObjectiveNamesAndNotTheirRanges() {
        assertEquals(List.of("a.b", "c_d", "E-1"), Needs.NOTHING.with("scores", "{a.b=1.., c_d = ..5,E-1=3}").scores());
        assertEquals(List.of(), Needs.NOTHING.with("scores", "{}").scores());
    }

    @Test public void whoeverLosesAScoreIsForgotten() {
        var board = new Scoreboard();
        var kills = board.addObjective("kills", ObjectiveCriteria.DUMMY, Component.empty(), ObjectiveCriteria.RenderType.INTEGER);
        var deaths = board.addObjective("deaths", ObjectiveCriteria.DUMMY, Component.empty(), ObjectiveCriteria.RenderType.INTEGER);
        var holders = new Selectors.Holders();
        for (int mob = 0; mob < 100; mob++) for (var objective : List.of(kills, deaths)) holders.add(objective, new UUID(0, mob).toString());
        for (int mob = 0; mob < 60; mob++) holders.remove(null, new UUID(0, mob).toString());
        for (int mob = 60; mob < 100; mob++) holders.remove(kills, new UUID(0, mob).toString());
        assertEquals(0, holders.size(kills));
        assertEquals(40, holders.size(deaths));
    }

    @Test public void aSelectorWithoutEitherStaysPlain() {
        assertSame(Needs.NOTHING, Needs.NOTHING.with("type", "pig").with("limit", "1"));
    }
}
