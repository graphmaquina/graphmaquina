package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Which of several equally short paths {@code SG805} reports: the one that starts from the first state of the enum,
 * so the message stays the same when the bindings of a machine are written in another order.
 */
class SubmachineCycleOrderTest {

    @Test
    void sg805StartsFromTheFirstStateWhateverTheOrderOfTheBindings() {
        String draft = TypedSubmachineTest.BOUND.replace("state = REVIEW", "state = DRAFT");
        for (String bindings : List.of(TypedSubmachineTest.BOUND + draft, draft + TypedSubmachineTest.BOUND)) {
            Map<TypeName, String> sources = TypedSubmachineTest.bound(bindings);
            TypedSubmachineTest.bindDocsToPages(sources);

            Compilation.Result result = Compilation.compileTyped(sources);

            assertEquals(List.of(
                    "[" + DiagnosticCode.SG805 + "] the sub-machines of Docs contain Docs again: Docs.DRAFT ->"
                            + " Pages.OPEN -> Docs",
                    "[" + DiagnosticCode.SG805 + "] the sub-machines of Pages contain Pages again: Pages.OPEN ->"
                            + " Docs.DRAFT -> Pages"),
                    result.errors().stream().sorted().toList(), bindings + "\n" + result.describe());
        }
    }
}
