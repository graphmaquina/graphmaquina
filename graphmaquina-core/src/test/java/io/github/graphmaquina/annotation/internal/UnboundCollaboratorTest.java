package io.github.graphmaquina.annotation.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/** The receiver a companion's {@code structure()} calls an instance member of a collaborator on never answers. */
class UnboundCollaboratorTest {

    /** A collaborator, nested as the host of an application may be. */
    private static final class Actions { }

    @Test
    void ofAlwaysThrowsNamingTheCollaboratorAndTheCompanion() {
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> UnboundCollaborator.of(Actions.class, UnboundCollaboratorTest.class));
        assertEquals("io.github.graphmaquina.annotation.internal.UnboundCollaboratorTest.structure() binds no"
                + " io.github.graphmaquina.annotation.internal.UnboundCollaboratorTest.Actions: build a machine from"
                + " io.github.graphmaquina.annotation.internal.UnboundCollaboratorTest.graph(...)",
                thrown.getMessage());
    }

    @Test
    void ofRefusesANullClass() {
        assertThrows(NullPointerException.class, () -> UnboundCollaborator.of(null, UnboundCollaboratorTest.class));
        assertThrows(NullPointerException.class, () -> UnboundCollaborator.of(Actions.class, null));
    }

    @Test
    void theMethodsTheCompanionDeclaresAreNamedGraphAndStructure() {
        assertEquals("graph", CompanionMethod.GRAPH.toString());
        assertEquals("structure", CompanionMethod.STRUCTURE.toString());
    }
}
