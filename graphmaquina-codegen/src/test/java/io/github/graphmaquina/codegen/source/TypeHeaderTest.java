package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.lang.model.element.ElementKind;
import org.junit.jupiter.api.Test;

/** Verifies the name a header derives from the canonical name of its declaration. */
class TypeHeaderTest {

    @Test
    void theSimpleNameIsTheLastSegmentOfTheCanonicalName() {
        assertEquals(new SimpleName("Status"), header("fx.Holder.Status").simpleName());
        assertEquals(new SimpleName("Order"), header("Order").simpleName());
    }

    private static TypeHeader header(String canonicalName) {
        return new TypeHeader(new TypeName(canonicalName), ElementKind.CLASS, Set.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), TypeHeader.Scope.BINARY, Optional.empty());
    }
}
