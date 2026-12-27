package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * An entity whose identity is a getter it inherits stops extending the type that declares it after the generator ran.
 */
class FormerSupertypeTest {

    @Test
    void sg503AGetterOfATypeTheEntityNoLongerExtendsIsNoReaderOfIt() {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.NAMED, """
                package fx;
                import io.github.graphmaquina.annotation.GraphProperty;
                public class Named {
                    @GraphProperty public String id() { return "doc"; }
                }
                """);
        sources.put(FxTypes.DOC, """
                package fx;
                import io.github.graphmaquina.annotation.GraphBindings;
                import io.github.graphmaquina.annotation.GraphProperty;
                @GraphBindings
                public final class Doc extends Named {
                    @GraphProperty private DocStatus status = DocStatus.DRAFT;
                    public DocStatus status() { return status; }
                    public void status(DocStatus value) { status = value; }
                }
                """);
        Compilation.Prepared prepared = Compilation.prepare(sources);
        ManifestEdits.original(prepared, FxTypes.DOC, (String entity) -> entity.replace(" extends Named", ""));

        Compilation.Result result = assertDoesNotThrow(() -> Compilation.compilePrepared(prepared));

        assertEquals(List.of("[" + DiagnosticCode.SG503 + "] Doc has no public reader for property 'id' returning"
                + " a value: the marker names fx.Named.id()"), result.errors(), result.describe());
    }
}
