package io.github.graphmaquina.test.internal;

import io.github.graphmaquina.test.GraphAssertionError;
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

    /** The word for an absence, in the expected or the actual slot of a failure. */
    public static final String NONE_TEXT = "none";

    private Checks() { }

    public static <T> T subject(String context, String property, Object expected, T actual) {
        if (actual == null) {
            fail(context, property, expected, null);
        }
        return actual;
    }

    public static <T> T present(String context, String property, Object expected, Optional<T> actual) {
        return actual.orElseThrow(() -> new GraphAssertionError(context, property, expected, null));
    }

    /**
     * The value under test as {@code variant}, the one of its sealed type's variants the view requires. The variant is
     * told by its class and a mismatch names both by their simple names, so a renamed variant changes the message and
     * never what the check accepts. No value at all fails as {@code subject} does.
     */
    public static <V> V narrow(String context, String property, @NonNull Class<V> variant, Object actual) {
        Object value = subject(context, property, variant.getSimpleName(), actual);
        if (!variant.isInstance(value)) {
            fail(context, property, variant.getSimpleName(), value.getClass().getSimpleName());
        }
        return variant.cast(value);
    }

    public static void equal(String context, String property, @NonNull Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            fail(context, property, expected, actual);
        }
    }

    public static void same(String context, String property, @NonNull Object expected, Object actual) {
        if (expected != actual) {
            fail(context, property, expected, actual);
        }
    }

    public static void fail(String context, String property, Object expected, Object actual) {
        throw new GraphAssertionError(context, property, expected, actual);
    }
}
