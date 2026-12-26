package consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.api.GuardResult;
import io.github.graphmaquina.test.GraphAssertionError;
import io.github.graphmaquina.test.internal.Checks;
import org.junit.jupiter.api.Test;

/** The comparisons every view shares, asked directly: what they answer, and what a failure of each one carries. */
class ChecksTest {

    @Test
    void theVariantAViewRequiresComesBackAsItsType() {
        GuardResult result = GuardResult.reject("not ready");
        GuardResult.Reject reject = Checks.narrow("guard result", "kind", GuardResult.Reject.class, result);
        assertSame(result, reject);
        assertEquals("not ready", reject.reason());
    }

    @Test
    void anotherVariantFailsWithTheSimpleNamesOfBoth() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.narrow("guard result", "kind", GuardResult.Reject.class, GuardResult.pass()));
        assertEquals("Reject", error.expected());
        assertEquals("Pass", error.actual());
        assertEquals("guard result: kind expected <Reject> but was <Pass>", error.getMessage());
    }

    @Test
    void noValueFailsWithANullActualValue() {
        GraphAssertionError error = assertThrows(GraphAssertionError.class,
                () -> Checks.narrow("guard result", "kind", GuardResult.Pass.class, null));
        assertEquals("guard result: kind expected <Pass> but was <null>", error.getMessage());
    }
}
