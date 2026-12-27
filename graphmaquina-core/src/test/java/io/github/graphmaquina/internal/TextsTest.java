package io.github.graphmaquina.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * How the library prints a value whose {@code toString()} the application wrote, a failure or a flow value, and an
 * identity after its machine key: printing never fails for it.
 */
class TextsTest {

    private static final String UNPRINTABLE = "unprintable";

    /** A value that prints whatever its supplier answers or throws. */
    private record Printed(Supplier<String> text) {
        @Override
        public String toString() {
            return text.get();
        }
    }

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> void sneaky(Throwable thrown) throws X {
        throw (X) thrown;
    }

    @Test
    void aValuePrintsAsItsToString() {
        assertEquals("disk full", Texts.show(new Printed(() -> "disk full")));
    }

    @Test
    void aNullValueIsRefused() {
        assertEquals("value is marked non-null but is null",
                assertThrows(NullPointerException.class, () -> Texts.show(null)).getMessage());
    }

    @Test
    void aToStringThatAnswersNullPrintsAMarker() {
        assertEquals("<toString returned null>", Texts.show(new Printed(() -> null)));
    }

    @Test
    void aToStringThatThrowsPrintsTheClassOfWhatItThrew() {
        assertEquals("<toString threw java.lang.IllegalStateException>", Texts.show(new Printed(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        })));
        assertEquals("<toString threw java.io.IOException>", Texts.show(new Printed(() -> {
            TextsTest.<RuntimeException>sneaky(new IOException(UNPRINTABLE));
            return "never";
        })));
    }

    @Test
    void anErrorFromToStringPropagates() {
        AssertionError fatal = new AssertionError("broken toString");
        assertSame(fatal, assertThrows(AssertionError.class, () -> Texts.show(new Printed(() -> {
            throw fatal;
        }))));
    }

    @Test
    void anIdentityPrintsAsItsToString() {
        assertEquals("o-1", Texts.showIdentity(new Printed(() -> "o-1")));
    }

    @Test
    void aNullIdentityIsRefused() {
        assertEquals("id is marked non-null but is null",
                assertThrows(NullPointerException.class, () -> Texts.showIdentity(null)).getMessage());
    }

    @Test
    void anIdentityWhoseToStringAnswersNullPrintsNull() {
        assertEquals("null", Texts.showIdentity(new Printed(() -> null)));
    }

    @Test
    void anIdentityWhoseToStringThrowsPrintsTheClassOfWhatItThrew() {
        assertEquals("<toString threw java.lang.IllegalStateException>", Texts.showIdentity(new Printed(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        })));
        assertEquals("<toString threw java.io.IOException>", Texts.showIdentity(new Printed(() -> {
            TextsTest.<RuntimeException>sneaky(new IOException(UNPRINTABLE));
            return "never";
        })));
    }

    @Test
    void anErrorFromAnIdentitysToStringPropagates() {
        AssertionError fatal = new AssertionError("broken toString");
        assertSame(fatal, assertThrows(AssertionError.class, () -> Texts.showIdentity(new Printed(() -> {
            throw fatal;
        }))));
    }
}
