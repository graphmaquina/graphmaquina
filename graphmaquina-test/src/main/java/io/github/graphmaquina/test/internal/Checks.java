package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.test.CheckedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.ViewContext;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.NonNull;

/**
 * Comparisons shared by every typed assertion, raising {@link GraphAssertionError} on mismatch.
 * A view calls {@code subject} before dereferencing the value under test, so that a null subject fails
 * as an inspectable assertion instead of a bare {@link NullPointerException}, and a view that holds the
 * value under test in an {@link Optional} calls {@code present}, which fails the same way, with a null
 * actual value, when the optional is empty; {@code equal} and {@code same} instead treat a null expected
 * value as a programming error in the calling test and raise {@link NullPointerException} from
 * {@link Objects#requireNonNull}. A view validates its own required arguments before it guards the
 * subject, so a null expected value stays a programming error even when the subject is null too.
 */
public final class Checks {

    private Checks() { }

    public static <T> T subject(ViewContext context, CheckedProperty property, Object expected, T actual) {
        if (actual == null) {
            fail(context, property, expected, null);
        }
        return actual;
    }

    public static <T> T present(ViewContext context, CheckedProperty property, Object expected, Optional<T> actual) {
        return actual.orElseThrow(() -> mismatch(context, property, expected, null));
    }

    /**
     * The value under test as {@code variant}, the one of its sealed type's variants the view requires. The variant is
     * told by its class and a mismatch names both by their simple names, so a renamed variant changes the message and
     * never what the check accepts. No value at all fails as {@code subject} does.
     */
    public static <V> V narrow(
            ViewContext context, CheckedProperty property, @NonNull Class<V> variant, Object actual) {
        Object value = subject(context, property, variant.getSimpleName(), actual);
        if (!variant.isInstance(value)) {
            fail(context, property, variant.getSimpleName(), value.getClass().getSimpleName());
        }
        return variant.cast(value);
    }

    /**
     * The element of {@code actual} at {@code index}. A position past the end fails on
     * {@link CheckedProperty.IndexPresent}, while a negative one, which no list can hold, is a programming error in the
     * calling test and raises {@link IllegalArgumentException}.
     */
    public static <T> T elementAt(ViewContext context, List<T> actual, int index) {
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
        equal(context, new CheckedProperty.IndexPresent(index), Boolean.TRUE, index < actual.size());
        return actual.get(index);
    }

    public static void equal(ViewContext context, CheckedProperty property, @NonNull Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            fail(context, property, expected, actual);
        }
    }

    public static void same(ViewContext context, CheckedProperty property, @NonNull Object expected, Object actual) {
        if (expected != actual) {
            fail(context, property, expected, actual);
        }
    }

    public static void fail(ViewContext context, CheckedProperty property, Object expected, Object actual) {
        throw mismatch(context, property, expected, actual);
    }

    /** The failure of an expectation that is fixed words on both sides. */
    public static GraphAssertionError unmet(
            ViewContext context, CheckedProperty property, Wording.Wanted wanted, Wording.Found found) {
        return mismatch(context, property, wanted, found);
    }

    /** The failure of a check over any two values, holding the text of the ones that are a {@link Wording}. */
    public static GraphAssertionError mismatch(
            ViewContext context, CheckedProperty property, Object expected, Object actual) {
        return new GraphAssertionError(context, property, Wording.plain(expected), Wording.plain(actual));
    }

    /** What was expected and what was there instead, for a text that is not a {@link GraphAssertionError}'s. */
    public static String describeMismatch(Object expected, Object actual) {
        return "expected " + expected + " but was " + actual;
    }
}
