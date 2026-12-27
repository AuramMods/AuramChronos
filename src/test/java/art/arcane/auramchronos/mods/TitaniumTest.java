package art.arcane.auramchronos.mods;

import com.google.common.collect.ImmutableMap;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.Assert.*;

public class TitaniumTest {
    @Test public void aNewMapOrAnEditInPlaceRetiresTheOldList() {
        var map = new LinkedHashMap<Integer, String>();
        map.put(7, "first");
        map.put(2, "second");
        var recipes = new Titanium.Recipes<Object, String>(map);
        assertTrue(recipes.current(map));
        assertFalse(recipes.current(new LinkedHashMap<>(map)));
        map.put(7, new String("first"));
        assertFalse(recipes.current(map));
        map.put(7, "first");
        map.put(7, map.remove(7));
        assertFalse(recipes.current(map));
        map.clear();
        assertFalse(recipes.current(map));
        assertEquals(List.of("first", "second"), recipes.values);
    }

    @Test public void oneReaderCanEditWithoutAffectingTheNext() {
        var map = ImmutableMap.of(2, "a", 1, "b", 5, "c");
        var recipes = new Titanium.Recipes<Object, String>(map);
        var one = new Titanium.RecipeView<>(recipes.values);
        var other = new Titanium.RecipeView<>(recipes.values);
        assertTrue(recipes.current(map));
        one.set(0, "changed");
        one.subList(1, 3).clear();
        one.add("new");
        assertEquals(List.of("changed", "new"), one);
        assertEquals(List.of("a", "b", "c"), other.stream().toList());
        assertTrue(new Titanium.RecipeView<>(other).remove("b"));
        assertEquals(recipes.values, other);
    }

    @Test public void onlyTheShortListIsRememberedAndTheFirstMatchCanChange() {
        var recipes = new Titanium.Recipes<String, String>(ImmutableMap.of(4, "skip", 3, "custom", 1, "plain"));
        assertEquals("plain", recipes.first("stone", r -> !r.equals("skip"), r -> r.equals("plain")));
        assertEquals("custom", recipes.first("stone", r -> { throw new AssertionError(); }, r -> true));
        assertNull(recipes.first("stone", r -> { throw new AssertionError(); }, r -> false));
        assertNull(recipes.first("void", r -> false, r -> { throw new AssertionError(); }));
    }
}
