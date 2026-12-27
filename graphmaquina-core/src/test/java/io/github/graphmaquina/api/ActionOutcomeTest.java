package io.github.graphmaquina.api;

import static io.github.graphmaquina.fixtures.SharedTexts.BLANK_REASON;
import static io.github.graphmaquina.fixtures.SharedTexts.DECLINED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The failure kind a failed {@link ActionOutcome} carries: the one the action named, or none, validated alike by the
 * factory and by the canonical constructor.
 */
class ActionOutcomeTest {

    private static final String INVALID = " is not a failure kind; a failure kind is a named final class or record"
            + " that implements FailureKind and is not an interface, an enum, a local or anonymous class, or a"
            + " Throwable";

    private static final String CARD_DECLINED = "card declined";

    /** A failure kind declared the canonical way. */
    record Declined() implements FailureKind { }

    /** Concrete, but open to subclasses: not a failure kind. */
    static class OpenKind implements FailureKind { }

    @Test
    void failedWithAKindCarriesItBesideTheReason() {
        ActionOutcome.Failed failed = assertInstanceOf(ActionOutcome.Failed.class,
                ActionOutcome.failed(Declined.class, CARD_DECLINED));
        assertEquals(CARD_DECLINED, failed.reason());
        assertEquals(Optional.of(Declined.class), failed.failureKind());
        assertEquals(new ActionOutcome.Failed(CARD_DECLINED, Optional.of(Declined.class)), failed);
    }

    @Test
    void failedWithoutAKindCarriesNone() {
        ActionOutcome.Failed failed = assertInstanceOf(ActionOutcome.Failed.class, ActionOutcome.failed(DECLINED));
        assertEquals(Optional.empty(), failed.failureKind());
        assertEquals(new ActionOutcome.Failed(DECLINED), failed);
        assertEquals(new ActionOutcome.Failed(DECLINED, Optional.empty()), failed);
        assertNotEquals(ActionOutcome.failed(Declined.class, DECLINED), failed);
    }

    @Test
    void theFactoryAndTheCanonicalConstructorRefuseAnInvalidKind() {
        IllegalArgumentException byFactory = assertThrows(IllegalArgumentException.class,
                () -> ActionOutcome.failed(OpenKind.class, DECLINED));
        assertEquals(OpenKind.class.getName() + INVALID, byFactory.getMessage());
        IllegalArgumentException byConstructor = assertThrows(IllegalArgumentException.class,
                () -> new ActionOutcome.Failed(DECLINED, Optional.of(OpenKind.class)));
        assertEquals(OpenKind.class.getName() + INVALID, byConstructor.getMessage());
    }

    /** Only raw types get a class that does not implement FailureKind this far: it is refused all the same. */
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void aRawClassThatIsNotAKindIsRefused() {
        Class raw = String.class;
        assertThrows(IllegalArgumentException.class, () -> ActionOutcome.failed(raw, DECLINED));
        Optional forged = Optional.of(String.class);
        assertThrows(IllegalArgumentException.class, () -> new ActionOutcome.Failed(DECLINED, forged));
    }

    @Test
    void aNullKindOptionalOrReasonIsRefusedWithItsName() {
        NullPointerException kind = assertThrows(NullPointerException.class,
                () -> ActionOutcome.failed(null, DECLINED));
        assertTrue(kind.getMessage().startsWith("kind"), kind.getMessage());
        NullPointerException optional = assertThrows(NullPointerException.class,
                () -> new ActionOutcome.Failed(DECLINED, null));
        assertTrue(optional.getMessage().startsWith("failureKind"), optional.getMessage());
        NullPointerException reason = assertThrows(NullPointerException.class,
                () -> ActionOutcome.failed(Declined.class, null));
        assertTrue(reason.getMessage().startsWith("reason"), reason.getMessage());
    }

    @Test
    void aBlankReasonIsRefusedWithAKindToo() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> ActionOutcome.failed(Declined.class, " "));
        assertEquals(BLANK_REASON, error.getMessage());
    }
}
