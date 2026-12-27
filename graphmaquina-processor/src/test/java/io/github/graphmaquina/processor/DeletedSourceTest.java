package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.name.PackageName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * A source deleted after the generator ran leaves generated sources and a manifest that name its type. The manifest is
 * stale, which is {@code SG602} saying what it names that is gone, beside what javac says of the missing type itself.
 */
class DeletedSourceTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Doc            | describes fx.DocActionsRefs.Publish over fx.DocActions.publish
            DocStatus      | over the state enum fx.DocStatus, which
            DocTransition  | over the transition enum fx.DocTransition, which
            DocActions     | on the host fx.DocActions, which this compilation does not declare
            Docs           | whose machine this compilation does not declare
            Page           | describes fx.DocActionsRefs.Ready over fx.DocActions.ready
            PageStatus     | over the state enum fx.PageStatus, which
            PageTransition | over the transition enum fx.PageTransition, which
            Pages          | whose peer this compilation does not declare
            """)
    void sg602AManifestThatNamesATypeDeletedAfterItWasGenerated(SimpleName deleted, String claim) throws IOException {
        Compilation.Prepared prepared = Compilation.prepare(TypedFixtures.watching());
        Files.delete(Compilation.sourceFile(prepared.request().sources().get(0), new PackageName("fx").type(deleted)));

        Compilation.Result result = assertDoesNotThrow(() -> Compilation.compilePrepared(prepared));

        List<String> stale = result.errors().stream()
                .filter((String error) -> error.startsWith("[" + DiagnosticCode.SG602 + "]")).toList();
        assertEquals(1, stale.size(), result.describe());
        assertTrue(stale.get(0).contains(claim), result.describe());
    }
}
