package io.github.graphmaquina.internal;

import static io.github.graphmaquina.fixtures.SharedTexts.BROKEN_TO_STRING;
import static io.github.graphmaquina.fixtures.SharedTexts.UNPRINTABLE;
import static io.github.graphmaquina.fixtures.SharedTexts.UNREACHED;
import static io.github.graphmaquina.fixtures.SharedTexts.VALUE;
import static io.github.graphmaquina.fixtures.SharedTexts.toStringThrew;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * How the library prints a value whose {@code toString()} the application wrote, a failure or a flow value, an identity
 * after its machine key, and the text of a refusal: printing fails only for an Error that one of them throws.
 */
class TextsTest {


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
        assertEquals(VALUE, Texts.show(new Printed(() -> VALUE)));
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
        assertEquals(toStringThrew(IllegalStateException.class), Texts.show(new Printed(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        })));
        assertEquals(toStringThrew(IOException.class), Texts.show(new Printed(() -> {
            TextsTest.<RuntimeException>sneaky(new IOException(UNPRINTABLE));
            return UNREACHED;
        })));
    }

    @Test
    void anErrorFromToStringPropagates() {
        AssertionError fatal = new AssertionError(BROKEN_TO_STRING);
        assertSame(fatal, assertThrows(AssertionError.class, () -> Texts.show(new Printed(() -> {
            throw fatal;
        }))));
    }

    @Test
    void theTextOfARefusalPrintsAsItIsOrAsAMarker() {
        assertEquals(VALUE, Texts.showText(() -> VALUE));
        assertEquals(" ", Texts.showText(() -> " "));
        assertEquals("<text returned null>", Texts.showText(() -> null));
        assertEquals("<text threw java.lang.IllegalStateException>", Texts.showText(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        }));
    }

    @Test
    void anErrorFromTheTextOfARefusalPropagates() {
        AssertionError fatal = new AssertionError(BROKEN_TO_STRING);
        assertSame(fatal, assertThrows(AssertionError.class, () -> Texts.showText(() -> {
            throw fatal;
        })));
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
        assertEquals(toStringThrew(IllegalStateException.class), Texts.showIdentity(new Printed(() -> {
            throw new IllegalStateException(UNPRINTABLE);
        })));
        assertEquals(toStringThrew(IOException.class), Texts.showIdentity(new Printed(() -> {
            TextsTest.<RuntimeException>sneaky(new IOException(UNPRINTABLE));
            return UNREACHED;
        })));
    }

    @Test
    void anErrorFromAnIdentitysToStringPropagates() {
        AssertionError fatal = new AssertionError(BROKEN_TO_STRING);
        assertSame(fatal, assertThrows(AssertionError.class, () -> Texts.showIdentity(new Printed(() -> {
            throw fatal;
        }))));
    }
}
