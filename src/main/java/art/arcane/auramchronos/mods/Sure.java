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

    /** Runs both and returns what the original says. */
    static <Answer> Answer checked(Patch patch, Supplier<Answer> quick, Supplier<Answer> original, BiPredicate<Answer, Answer> same) {
        long start = System.nanoTime();
        var answer = quick.get();
        long middle = System.nanoTime();
        var expected = original.get();
        patch.compare(middle - start, answer == null ? 0 : System.nanoTime() - middle);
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
        long start = System.nanoTime();
        boolean skip = pointless.getAsBoolean();
        long middle = System.nanoTime();
        if (skip && gate.getAsBoolean()) patch.wrong(() -> "skipped something that would have happened");
        long checked = System.nanoTime();
        original.run();
        patch.compare(middle - start, skip ? System.nanoTime() - checked : 0);
    }
}
