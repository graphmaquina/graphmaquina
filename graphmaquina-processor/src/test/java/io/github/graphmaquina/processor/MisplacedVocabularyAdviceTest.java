package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Vocabulary written where no builder reads it: the refusal says where the same declaration would be read. */
class MisplacedVocabularyAdviceTest {

    @Test
    void anEdgeOnADefaultMethodBelongsOnAnOperationOrOnTheFacade() {
        Compilation.Result result = Compilation.compileTyped(Fixtures.withDocs(Fixtures.DOCS_HEADER,
                Fixtures.DOCS_BODY.with("""
                    @DocsGraph.Transition(id = RETURN, from = PUBLISHED, to = REVIEW)
                    default Outcome<Doc, DocStatus, DocTransition> reopen(Doc doc) { return submit(doc); }
                """)));

        assertEquals(List.of("[" + DiagnosticCode.SG504 + "] reopen is a default method, so its"
                + " fx.DocsGraph.Transition is never read: an edge is declared on an abstract operation of Docs, or on"
                + " Docs itself"), result.errors(), result.describe());
    }

    @Test
    void anEdgeOnATypeThatIsNoMachineBelongsOnItsFacade() {
        Map<TypeName, String> sources = Fixtures.validDocs();
        sources.put(new TypeName("fx.Service"), """
                package fx;
                public interface Service {
                    @DocsGraph.Transition(id = DocTransition.RETURN, from = DocStatus.PUBLISHED, to = DocStatus.REVIEW)
                    void reopen(Doc doc);
                }
                """);

        Compilation.Result result = Compilation.compileTyped(sources);

        assertEquals(List.of("[" + DiagnosticCode.SG606 + "] fx.DocsGraph.Transition is read on a @GenerateGraphApi"
                + " interface and its abstract methods only, so it is never read on fx.Service.reopen: declare it on"
                + " fx.Docs, whose vocabulary it is"), result.errors(), result.describe());
    }
}
