package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.ActionName;
import io.github.graphmaquina.name.TransitionName;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A companion keeps every character of the names it writes, whatever encoding the compilation reads
 * its sources in. javac's {@code Filer} writes a generated source in that encoding and replaces a character the
 * encoding cannot represent with {@code ?}, so the processor writes every character outside printable ASCII as a
 * Unicode escape, which javac reads back in any encoding. Every fixture spells such a character as a Unicode escape
 * too, which an ISO-8859-1 source allows.
 */
class CompanionEncodingTest {

    private static final Charset LATIN_1 = StandardCharsets.ISO_8859_1;

    /**
     * The name of an operation beyond Latin-1, which its action takes, reaches the graph unchanged from an ISO-8859-1
     * build: the companion writes it as a text and as the method it implements.
     */
    @Test
    void keepsACallbackNameTheSourceEncodingCannotRepresent() throws Exception {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS).replace(" publish(", " publish\\u03a9("));

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, LATIN_1));

        assertTrue(result.success(), result.describe());
        assertEquals(new ActionName("publish\u03a9"),
                graph(result).transitions().iterator().next().action().orElseThrow().name());
    }

    /**
     * A transition constant beyond Latin-1 is written into the companion as the identifier it is, so the
     * companion of an ISO-8859-1 build compiles and its graph declares the edge under that constant.
     */
    @Test
    void keepsAnIdentifierTheSourceEncodingCannotRepresent() throws Exception {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        for (Map.Entry<TypeName, String> source : TypedFixtures.minimal().entrySet()) {
            sources.put(source.getKey(), source.getValue()
                    .replaceAll("\\b%s\\b".formatted(TypedFixtures.PUBLISH), "PUBLISH_\\\\u03a9"));
        }

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, LATIN_1));

        assertTrue(result.success(), result.describe());
        List<TransitionName> identifiers = new ArrayList<>();
        for (TransitionSpec<Object, ?, ?> transition : graph(result).transitions()) {
            identifiers.add(TransitionName.of(transition.transition()));
        }
        assertEquals(List.of(new TransitionName("PUBLISH_\u03a9")), identifiers);
    }

    /** The graph the companion builds, over a fresh instance of the action host. */
    @SuppressWarnings("unchecked")
    private static GraphDefinition<Object, ?, ?> graph(Compilation.Result result) throws Exception {
        Class<?> actions = result.load(FxTypes.DOC_ACTIONS);
        return (GraphDefinition<Object, ?, ?>) result.load(FxTypes.DOCS_RUNTIME)
                .getMethod(CompanionMembers.GRAPH.value(), actions)
                .invoke(null, actions.getConstructor().newInstance());
    }
}
