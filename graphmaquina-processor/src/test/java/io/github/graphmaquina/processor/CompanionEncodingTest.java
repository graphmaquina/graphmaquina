package io.github.graphmaquina.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.api.GraphDefinition;
import io.github.graphmaquina.api.TransitionSpec;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.name.TransitionName;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * A companion keeps every character of the names and the texts it writes, whatever encoding the compilation reads
 * its sources in. javac's {@code Filer} writes a generated source in that encoding and replaces a character the
 * encoding cannot represent with {@code ?}, and no encoding represents an unpaired surrogate, so the processor
 * writes every character outside printable ASCII as a Unicode escape, which javac reads back in any encoding. Every
 * fixture spells such a character as a Unicode escape too, which an ISO-8859-1 source allows.
 */
class CompanionEncodingTest {

    private static final Charset LATIN_1 = StandardCharsets.ISO_8859_1;

    /** A policy text beyond Latin-1 reaches the graph unchanged from an ISO-8859-1 build. */
    @Test
    void keepsATextTheSourceEncodingCannotRepresent() throws Exception {
        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(
                withOtherwise("\"price in \\u20ac\""), LATIN_1));

        assertTrue(result.success(), result.describe());
        assertEquals("price in \u20ac", otherwise(result), result.generated(FxTypes.DOCS_RUNTIME));
    }

    /**
     * A transition constant beyond Latin-1 is written into the companion as the identifier it is, so the
     * companion of an ISO-8859-1 build compiles and its graph declares the edge under that constant.
     */
    @Test
    void keepsAnIdentifierTheSourceEncodingCannotRepresent() throws Exception {
        Map<TypeName, String> sources = new LinkedHashMap<>();
        for (Map.Entry<TypeName, String> source : TypedFixtures.minimal().entrySet()) {
            sources.put(source.getKey(),
                    source.getValue().replace(TypedFixtures.PUBLISH.value(), "PUBLISH_\\u03a9"));
        }

        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(sources, LATIN_1));

        assertTrue(result.success(), result.describe());
        List<TransitionName> identifiers = new ArrayList<>();
        for (TransitionSpec<Object, ?, ?> transition : graph(result).transitions()) {
            identifiers.add(TransitionName.of(transition.transition()));
        }
        assertEquals(List.of(new TransitionName("PUBLISH_\u03a9")), identifiers);
    }

    /** No encoding represents an unpaired surrogate, not even UTF-8, so it is escaped in every build. */
    @Test
    void keepsAnUnpairedSurrogateInAUtf8Build() throws Exception {
        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(
                withOtherwise("\"half \\uD800 pair\""), StandardCharsets.UTF_8));

        assertTrue(result.success(), result.describe());
        assertEquals("half \uD800 pair", otherwise(result), result.generated(FxTypes.DOCS_RUNTIME));
    }

    /**
     * A backslash starts a Unicode escape only after an even run of backslashes. The companion doubles every
     * backslash of a text, so the escape of a character that follows one still reads as that character, and the
     * text of an escape that follows one still reads as text: a backslash before the euro sign, and a backslash
     * before the five characters {@code u0041}, come back as written.
     */
    @Test
    void keepsTheBackslashesBeforeAnEscapeAndTheTextOfAnEscape() throws Exception {
        Compilation.Result result = Compilation.compilePrepared(Compilation.prepare(
                withOtherwise("\"\\\\\\u20ac and \\\\u0041\""), LATIN_1));

        assertTrue(result.success(), result.describe());
        assertEquals("\\" + "\u20ac" + " and " + "\\" + "u0041", otherwise(result),
                result.generated(FxTypes.DOCS_RUNTIME));
    }

    /** The smallest machine, its draft's {@code otherwise} replaced by {@code literal}, written verbatim. */
    private static Map<TypeName, String> withOtherwise(String literal) {
        Map<TypeName, String> sources = TypedFixtures.minimal();
        sources.put(FxTypes.DOCS, sources.get(FxTypes.DOCS)
                .replace("otherwise = \"publish before finishing\"", "otherwise = " + literal));
        return sources;
    }

    /** The {@code otherwise} of the draft's policy in the graph the companion builds. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String otherwise(Compilation.Result result) throws Exception {
        Enum draft = (Enum) result.load(FxTypes.DOC_STATUS).getEnumConstants()[0];
        return ((GraphDefinition) graph(result)).policy(draft).otherwise().text();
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
