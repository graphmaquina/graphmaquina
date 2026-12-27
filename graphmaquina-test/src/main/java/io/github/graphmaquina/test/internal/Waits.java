package io.github.graphmaquina.test.internal;

import java.time.Duration;
import lombok.NonNull;

/** What the bounded waits of this module share: the check of their budget and how their failures show it. */
public final class Waits {

    private Waits() { }

    /**
     * The budget in nanoseconds.
     *
     * @throws IllegalArgumentException if it is not positive or does not fit in nanoseconds
     */
    public static long budgetNanos(@NonNull Duration budget) {
        if (budget.isZero() || budget.isNegative()) {
            throw new IllegalArgumentException("the budget must be positive, not " + budget);
        }
        try {
            return budget.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException("the budget does not fit in nanoseconds: " + budget, overflow);
        }
    }

    /** What a wait with that budget expects, the expected value of its failure. */
    public static String describeBudget(Duration budget) {
        return "within " + budget;
    }
}
