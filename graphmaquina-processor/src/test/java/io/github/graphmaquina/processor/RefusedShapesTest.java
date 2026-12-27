package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Declarations that javac lets through to the processor and that no machine can be built from: each is refused by the
 * one diagnostic that says what is wrong with it.
 */
class RefusedShapesTest {

    @Test
    void sg507AnEdgeThatLeavesNoState() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("from = DRAFT", "from = {}"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG507 + "] from must name at least one state"), result.errors(),
                result.describe());
    }

    /** A condition is handed a collection of the peers, which no {@code String} parameter can take. */
    @Test
    void sg604AConditionThatCannotTakeTheCollectionOfPeers() {
        Compilation.Result result = Compilation.compileTyped(Map.of(new TypeName("fx.Conditions"), """
                package fx;
                import io.github.graphmaquina.annotation.GraphCondition;
                import io.github.graphmaquina.api.PeerView;
                public final class Conditions {
                    public enum State { OPEN }
                    public enum Id { FINISH }
                    @GraphCondition public boolean ready(Object owner, String peers, PeerView<Object, State, Id> view) {
                        return true;
                    }
                }
                """));

        assertEquals(List.of("[" + DiagnosticCode.SG604 + "] fx.Conditions.ready does not have the signature of a"
                + " condition: expected boolean from the entity, a supertype of Collection and a PeerView"),
                result.errors(), result.describe());
    }

    /**
     * An interface that redeclares {@code hashCode} with another primitive result asks for a method the companion
     * cannot have beside the one it inherits from {@code Object}.
     */
    @Test
    void sg504AnInheritedRedeclarationWithAnotherPrimitiveResult() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(new TypeName("fx.Counted"), "package fx;\npublic interface Counted { long hashCode(); }\n");
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace("extends Machine<", "extends Counted, Machine<"));

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG504 + "] Docs inherits hashCode from fx.Counted, which redeclares"
                + " Object.hashCode with a result the generated companion's hashCode cannot return: declare it in"
                + " fx.Counted with the result Object.hashCode has, or leave the redeclaration out"),
                result.errors(), result.describe());
    }
}
