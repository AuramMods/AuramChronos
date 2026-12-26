package art.arcane.auramchronos.mods;

import art.arcane.auramchronos.Patch;

import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The two shapes most patches have, with the comparison a test world asks for. */
final class Sure {
    private Sure() {}

    /** A quicker way to the same answer. It returns null when it cannot tell, and the original decides. */
    static <Answer> Answer answer(Patch patch, Supplier<Answer> quick, Supplier<Answer> original, BiPredicate<Answer, Answer> same) {
        if (!patch.on()) return original.get();
        if (!patch.checking()) {
            var answer = quick.get();
            return answer != null ? answer : original.get();
        }
        return checked(patch, quick, original, same);
    }

    private static boolean turns;

    /** Runs both and returns what the original says. Whoever goes first pays for fetching the blocks, so they take turns. */
    static <Answer> Answer checked(Patch patch, Supplier<Answer> quick, Supplier<Answer> original, BiPredicate<Answer, Answer> same) {
        boolean first = turns = !turns;
        long start = System.nanoTime();
        var one = first ? quick.get() : original.get();
        long middle = System.nanoTime();
        var other = first ? original.get() : quick.get();
        long end = System.nanoTime();
        var answer = first ? one : other;
        var expected = first ? other : one;
        patch.compare(first ? middle - start : end - middle, answer == null ? 0 : first ? end - middle : middle - start);
        if (answer != null && !same.test(answer, expected)) patch.wrong(() -> answer + " instead of " + expected);
        return expected;
    }

    /** Leaves out work that is certain to come to nothing. The gate is what the original checks before it does anything. */
    static void unless(Patch patch, BooleanSupplier pointless, BooleanSupplier gate, Runnable original) {
        if (!patch.on()) {
            original.run();
            return;
        }
        if (!patch.checking()) {
            if (!pointless.getAsBoolean()) original.run();
            return;
        }
        boolean first = turns = !turns;
        long lead = first ? 0 : timed(original);
        long start = System.nanoTime();
        boolean skip = pointless.getAsBoolean();
        long quick = System.nanoTime() - start;
        if (skip && gate.getAsBoolean()) patch.wrong(() -> "skipped something that would have happened");
        if (first) lead = timed(original);
        patch.compare(quick, skip ? lead : 0);
    }

    private static long timed(Runnable work) {
        long start = System.nanoTime();
        work.run();
        return System.nanoTime() - start;
    }
}
