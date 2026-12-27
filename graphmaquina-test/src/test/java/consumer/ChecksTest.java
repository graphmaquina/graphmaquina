package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.test.CheckedProperty;
import io.github.graphmaquina.test.FixedProperty;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.ViewContext;
import io.github.graphmaquina.test.internal.Checks;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The comparisons every view shares, asked directly: what they answer, and what a failure of each one carries. */
class ChecksTest {

    private static final ViewContext CONTEXT = new ViewContext(Context.GUARD_RESULT.text());
    private static final List<String> TWO_ELEMENTS = List.of("a", "b");

    @Test
    void theVariantAViewRequiresComesBackAsItsType() {
        GuardResult result = GuardResult.reject(Reason.NOT_READY.text());
        GuardResult.Reject reject = Checks.narrow(CONTEXT, FixedProperty.KIND, GuardResult.Reject.class, result);
        assertSame(result, reject);
        assertEquals(Reason.NOT_READY.text(), reject.reason().text());
    }

    @Test
    void anotherVariantFailsWithTheSimpleNamesOfBoth() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.narrow(CONTEXT, FixedProperty.KIND, GuardResult.Reject.class, GuardResult.pass()));
        assertEquals(Variant.REJECT.text(), error.expected());
        assertEquals(Variant.PASS.text(), error.actual());
        assertEquals("guard result: kind expected <Reject> but was <Pass>", error.getMessage());
    }

    @Test
    void noValueFailsWithANullActualValue() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.narrow(CONTEXT, FixedProperty.KIND, GuardResult.Pass.class, null));
        assertEquals("guard result: kind expected <Pass> but was <null>", error.getMessage());
    }

    @Test
    void theElementAtAPositionIsAnsweredWhenTheListHoldsIt() {
        assertEquals("b", Checks.elementAt(CONTEXT, TWO_ELEMENTS, 1));
    }

    @Test
    void aPositionPastTheEndFailsOnItsPresence() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.elementAt(CONTEXT, TWO_ELEMENTS, 2));
        assertEquals(new CheckedProperty.IndexPresent(2), error.property());
        assertEquals("guard result: index 2 present expected <true> but was <false>", error.getMessage());
    }

    @Test
    void aNegativePositionIsAnErrorOfTheTest() {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> Checks.elementAt(CONTEXT, TWO_ELEMENTS, -1));
        assertEquals(ArgumentError.NEGATIVE_INDEX.message(), refused.getMessage());
    }
}
