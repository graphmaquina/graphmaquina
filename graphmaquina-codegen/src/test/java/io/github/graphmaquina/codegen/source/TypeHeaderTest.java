package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.ElementKind;
import org.junit.jupiter.api.Test;

/** Verifies the name a header derives from the canonical name of its declaration. */
class TypeHeaderTest {

    @Test
    void theSimpleNameIsTheLastSegmentOfTheCanonicalName() {
        assertEquals("Status", header("fx.Holder.Status").simpleName());
        assertEquals("Order", header("Order").simpleName());
    }

    private static TypeHeader header(String canonicalName) {
        return new TypeHeader(canonicalName, ElementKind.CLASS, Set.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), TypeHeader.Scope.BINARY, Optional.empty());
    }
}
