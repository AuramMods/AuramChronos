package art.arcane.auramchronos;

import org.junit.Test;

import static org.junit.Assert.*;

public class GatewaysTest {
    @Test public void quietSpanEndsAtSpawnAttentionOrLastCooldownTurn() {
        for (long age : new long[]{-2, 0, 160, 199, 200, 2399, 2400, 99999}) {
            for (int cooldown : new int[]{0, 1, 40, 100}) {
                var start = new Gateways.State(age, cooldown);
                int next = Gateways.next(start);
                for (int turn = 1; turn <= next; turn++) {
                    var action = Gateways.step(new Gateways.State(age + turn - 1, cooldown - turn + 1));
                    assertEquals(turn > cooldown, action.scan());
                    assertEquals(turn == next, action.attention() || age + turn == 200 || turn == cooldown);
                }
            }
        }
        assertFalse(Gateways.step(new Gateways.State(2399, 1)).attention());
        assertEquals(1, Gateways.next(new Gateways.State(Long.MAX_VALUE, 0)));
    }
}
