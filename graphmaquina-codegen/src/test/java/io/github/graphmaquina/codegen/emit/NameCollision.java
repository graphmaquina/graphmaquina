package io.github.graphmaquina.codegen.emit;

import io.github.graphmaquina.codegen.fixture.Unnamed;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import java.util.Map;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** The sources of a machine whose vocabulary declares an annotation named like a type of the machine. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
final class NameCollision {

    /** The compilation these sources are read in. */
    static final CompilationId COMPILATION = new CompilationId("unnamed");

    /** The machine {@link Unnamed#TICKETS} over a transition enum named {@code annotation}, of the unnamed package. */
    static Map<TypeName, String> ofTickets(SimpleName annotation) {
        return Map.of(
                Unnamed.DOC, "/** Entity fixture for the unnamed-package collision case. */ public class Doc {}",
                new TypeName("Phase"),
                "/** State enum used by the unnamed-package collision fixture. */ public enum Phase { OPEN, CLOSED }",
                new TypeName(annotation.value()),
                "/** Transition enum deliberately named %1$s for the %2$s fixture. */ public enum %1$s { CLOSE }"
                        .formatted(annotation, DiagnosticCode.SG603),
                Unnamed.TICKETS, """
                    import io.github.graphmaquina.annotation.GenerateGraphApi;
                    import io.github.graphmaquina.api.Machine;
                    /** Machine fixture using a deliberately conflicting %1$s transition enum. */
                    @GenerateGraphApi(reasons = io.github.graphmaquina.codegen.fixture.Refusal.class)
                    public interface Tickets extends Machine<Doc, Phase, %1$s> {}
                    """.formatted(annotation));
    }
}
