package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.SharedTexts.ENTITY;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.DayOfWeek;
import java.time.Month;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * What a reason answers: the text its enum gives, or the constant's name when it gives none, never its
 * {@code toString()}. A caller reads the constant back with the class of its enum, whether or not the constant has a
 * body of its own, and finds none with the class of another enum.
 */
class RejectionReasonTest {

    /** A constant with a text, one without, and one with a body, which is an instance of a subclass of the enum. */
    private enum TestReason implements RejectionReason {
        WORDED("the words"), WORDLESS, BODIED { };

        private final Optional<String> words;

        TestReason() {
            this.words = Optional.empty();
        }

        TestReason(String words) {
            this.words = Optional.of(words);
        }

        @Override
        public String text() {
            return words.orElseGet(RejectionReason.super::text);
        }

        @Override
        public String toString() {
            return "printed";
        }
    }

    /** The reasons of another machine. */
    private enum OtherReason implements RejectionReason { WORDED }

    private static Outcome.Rejected<String, DayOfWeek, Month> rejectedWith(RejectionReason reason) {
        return new Outcome.Rejected<>(ENTITY, DayOfWeek.MONDAY, Month.JANUARY, reason, RejectionKind.NO_TRANSITION,
                Optional.empty());
    }

    @Test
    void theTextIsTheOneTheEnumGives() {
        assertEquals("the words", TestReason.WORDED.text());
    }

    @Test
    void aConstantWithoutATextAnswersItsName() {
        assertEquals("WORDLESS", TestReason.WORDLESS.text());
        assertEquals("BODIED", TestReason.BODIED.text());
    }

    @Test
    void theClassOfTheEnumAnswersTheConstant() {
        assertEquals(Optional.of(TestReason.WORDED), rejectedWith(TestReason.WORDED).reason(TestReason.class));
        assertEquals(Optional.of(TestReason.BODIED), rejectedWith(TestReason.BODIED).reason(TestReason.class));
    }

    @Test
    void theClassOfAnotherEnumAnswersNone() {
        assertEquals(Optional.empty(), rejectedWith(TestReason.WORDED).reason(OtherReason.class));
        assertEquals(Optional.of(OtherReason.WORDED), rejectedWith(OtherReason.WORDED).reason(OtherReason.class));
    }

    @Test
    void theExplanationOfARefusalIsTheText() {
        assertEquals(Optional.of("the words"), rejectedWith(TestReason.WORDED).explanation());
        assertEquals(Optional.of("WORDLESS"), rejectedWith(TestReason.WORDLESS).explanation());
    }
}
