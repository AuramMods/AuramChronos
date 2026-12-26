package art.arcane.auramchronos;

import art.arcane.auramchronos.Selectors.Needs;
import org.junit.Test;

import java.util.List;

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

    @Test public void aSelectorWithoutEitherStaysPlain() {
        assertSame(Needs.NOTHING, Needs.NOTHING.with("type", "pig").with("limit", "1"));
    }
}
