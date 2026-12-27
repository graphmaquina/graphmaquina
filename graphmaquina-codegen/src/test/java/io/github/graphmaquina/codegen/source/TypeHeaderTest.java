package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.Unnamed;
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
        assertEquals(new SimpleName("Status"), header(Fx.HOLDER_STATUS).simpleName());
        assertEquals(new SimpleName("Order"), header(Unnamed.ORDER).simpleName());
    }

    private static TypeHeader header(TypeName canonicalName) {
        return new TypeHeader(canonicalName, ElementKind.CLASS, Set.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), TypeHeader.Scope.BINARY, Optional.empty());
    }
}
