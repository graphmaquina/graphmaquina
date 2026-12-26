package io.github.graphmaquina.codegen.emit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SpelledName;
import org.junit.jupiter.api.Test;

/**
 * Verifies the names derived for a host and its members: underscores and dots are dropped, the first letter of a
 * name and the one after each of them are upper-cased and no other letter changes case, the runtime and container
 * names add their suffix, and a name that does not normalize to a Java identifier is refused.
 */
class SymbolNamesTest {
    @Test
    void normalizesWordSeparatorsAndPreservesExistingCase() {
        assertEquals(new SimpleName("OuterInner"), SymbolNames.hostName(new SpelledName("Outer.Inner")));
        assertEquals(new SimpleName("HTTPActions"), SymbolNames.hostName(new SpelledName("HTTP_actions")));
        assertEquals(new SimpleName("Id"), SymbolNames.typeName(new SimpleName("Host"), new MemberName("_id")));
        assertEquals(new SimpleName("HasTitle"), SymbolNames.typeName(new SimpleName("Host"),
                new MemberName("has_title")));
        assertEquals(new SimpleName("URL"), SymbolNames.typeName(new SimpleName("Host"), new MemberName("URL")));
        assertEquals(new SimpleName("Authorize"), SymbolNames.typeName(new SimpleName("Host"),
                new MemberName("Authorize")));
        assertEquals(new SimpleName("HostRefs"), SymbolNames.typeName(new SimpleName("Host"),
                new MemberName("hostRefs")));
        assertEquals(new SimpleName("TicketsRuntime"), SymbolNames.runtimeName(new SpelledName("Tickets")));
        assertEquals(new SimpleName("OuterHTTPActionsRuntime"),
                SymbolNames.runtimeName(new SpelledName("Outer.HTTP_actions")));
        assertEquals(new SimpleName("OuterInnerRefs"), SymbolNames.containerName(new SpelledName("Outer.Inner")));
    }

    @Test
    void rejectsNamesThatCannotNormalizeToJavaIdentifiers() {
        for (String name : new String[] {"", "___", "_1id", "bad-name"}) {
            assertThrows(IllegalArgumentException.class, () -> SymbolNames.hostName(new SpelledName(name)), name);
            assertThrows(IllegalArgumentException.class, () ->
                    SymbolNames.typeName(new SimpleName("Host"), new MemberName(name)), name);
        }
    }
}
