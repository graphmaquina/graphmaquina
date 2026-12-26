package io.github.graphmaquina.maven;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins every byte of the requests this plugin writes for the generator: the members and their order, the spacing, and
 * the escapes of a text. The end-to-end tests only show that the generator can read them.
 */
class RequestDocumentTest {

    /** A text with every escape JSON needs, a control character without one of its own, and characters that need none. */
    private static final String ESCAPED = "a \"b\" c\\d\b\f\n\r\t\u0001\u001f/é\uD83D\uDE00\u007f";

    @Test
    void aGenerationRequestWritesTheMembersItsCompilationNamesInTheirOrder() {
        StateGraphMojo.Request request = new StateGraphMojo.Request(new File("/work/my \"app\""),
                List.of(Path.of("/work/src/main/java"), Path.of("/work/é/Orders.java")),
                List.of(Path.of("/m2/a b.jar")), Path.of("/work/target/generated-sources/graphmaquina"),
                Path.of("/work/target/generated-sources/annotations"), Path.of("/work/target/classes"),
                Path.of("/work/target/graphmaquina/main"), new CompilationId(ESCAPED), Optional.of(25),
                Optional.of(new EncodingName("ISO-8859-1")));

        assertEquals("""
                {
                  "projectDirectory": "/work/my \\"app\\"",
                  "sources": [
                    "/work/src/main/java",
                    "/work/é/Orders.java"
                  ],
                  "classpath": [
                    "/m2/a b.jar"
                  ],
                  "sourcesOutput": "/work/target/generated-sources/graphmaquina",
                  "processorSourcesOutput": "/work/target/generated-sources/annotations",
                  "classesOutput": "/work/target/classes",
                  "workDirectory": "/work/target/graphmaquina/main",
                  "compilationId": "a \\"b\\" c\\\\d\\b\\f\\n\\r\\t\\u0001\\u001f/é\uD83D\uDE00\u007f",
                  "release": 25,
                  "encoding": "ISO-8859-1"
                }
                """, RequestDocument.renderGeneration(request));
    }

    @Test
    void aGenerationRequestLeavesOutTheReleaseAndTheEncodingItsCompilationDoesNotName() {
        StateGraphMojo.Request request = new StateGraphMojo.Request(new File("/work"), List.of(), List.of(),
                Path.of("/work/sources"), Path.of("/work/annotations"), Path.of("/work/classes"),
                Path.of("/work/graphmaquina"), new CompilationId("g:a:main"), Optional.empty(), Optional.empty());

        assertEquals("""
                {
                  "projectDirectory": "/work",
                  "sources": [],
                  "classpath": [],
                  "sourcesOutput": "/work/sources",
                  "processorSourcesOutput": "/work/annotations",
                  "classesOutput": "/work/classes",
                  "workDirectory": "/work/graphmaquina",
                  "compilationId": "g:a:main"
                }
                """, RequestDocument.renderGeneration(request));
    }

    @Test
    void anExportRequestWritesTheClassesTheClasspathAndTheDirectoryOfTheDiagrams() {
        assertEquals("""
                {
                  "classesOutput": "/work/classes",
                  "classpath": [
                    "/work/classes",
                    "/m2/core.jar"
                  ],
                  "outputDirectory": "/work/dot"
                }
                """, RequestDocument.renderExport(Path.of("/work/classes"),
                List.of(Path.of("/work/classes"), Path.of("/m2/core.jar")), Path.of("/work/dot")));
    }

    @Test
    void aListRequestWritesTheClasspathAlone() {
        assertEquals("""
                {
                  "classpath": [
                    "/m2/a.jar",
                    "/m2/b.jar"
                  ]
                }
                """, RequestDocument.renderList(List.of(Path.of("/m2/a.jar"), Path.of("/m2/b.jar"))));
        assertEquals("""
                {
                  "classpath": []
                }
                """, RequestDocument.renderList(List.of()));
    }
}
