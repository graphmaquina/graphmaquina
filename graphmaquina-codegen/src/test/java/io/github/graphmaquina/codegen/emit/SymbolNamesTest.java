package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Verifies the names derived for a host and its members: underscores and dots are dropped, the first letter of a
 * name and the one after each of them are upper-cased and no other letter changes case, the runtime and container
 * names add their suffix, and a name that does not normalize to a Java identifier is refused.
 */
class SymbolNamesTest {

    /** A host whose name its members are compared with. */
    private static final SimpleName HOST = new SimpleName("Host");
    @Test
    void normalizesWordSeparatorsAndPreservesExistingCase() {
        assertEquals(new SimpleName("OuterInner"), SymbolNames.hostName(new SpelledName("Outer.Inner")));
        assertEquals(new SimpleName("HTTPActions"), SymbolNames.hostName(new SpelledName("HTTP_actions")));
        assertEquals(new SimpleName("Id"), SymbolNames.typeName(HOST, new MemberName("_id")));
        assertEquals(new SimpleName("HasTitle"), SymbolNames.typeName(HOST,
                new MemberName("has_title")));
        assertEquals(new SimpleName("URL"), SymbolNames.typeName(HOST, new MemberName("URL")));
        assertEquals(new SimpleName("Authorize"), SymbolNames.typeName(HOST,
                new MemberName("Authorize")));
        assertEquals(new SimpleName("HostRefs"), SymbolNames.typeName(HOST,
                new MemberName("hostRefs")));
        assertEquals(new SimpleName("TicketsRuntime"), SymbolNames.runtimeName(new SpelledName("Tickets")));
        assertEquals(new SimpleName("OuterHTTPActionsRuntime"),
                SymbolNames.runtimeName(new SpelledName("Outer.HTTP_actions")));
        assertEquals(new SimpleName("OuterInnerRefs"), SymbolNames.containerName(new SpelledName("Outer.Inner")));
    }

    @Test
    void rejectsNamesThatCannotNormalizeToJavaIdentifiers() {
        for (String name : List.of("", "___", "_1id", "bad-name")) {
            assertThrows(IllegalArgumentException.class, () -> SymbolNames.hostName(new SpelledName(name)), name);
            assertThrows(IllegalArgumentException.class, () ->
                    SymbolNames.typeName(HOST, new MemberName(name)), name);
        }
    }
}
