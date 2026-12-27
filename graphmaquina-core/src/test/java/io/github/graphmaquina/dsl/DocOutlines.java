package io.github.graphmaquina.dsl;

import io.github.graphmaquina.fixtures.DocNames;
import io.github.graphmaquina.name.MachineName;
import io.github.graphmaquina.name.StateName;
import io.github.graphmaquina.name.TransitionName;
import java.util.List;
import java.util.Set;

/**
 * The outlines over the names of the doc machine that {@link MachineOutlineValidatorTest} asserts on and
 * {@link OutlineValidationDifferentialTest} compares with the frozen validator.
 */
final class DocOutlines {

    static final MachineName MACHINE = new MachineName("Doc/DocStatus");
    static final List<StateName> STATES =
            List.of(DocNames.DRAFT, DocNames.REVIEW, DocNames.PUBLISHED, DocNames.ARCHIVED);
    static final List<TransitionName> CATALOG = List.of(DocNames.SUBMIT, DocNames.PUBLISH, DocNames.DISCARD,
            DocNames.SEND_BACK, DocNames.ARCHIVE, DocNames.RETOUCH);

    private DocOutlines() { }

    /** The doc machine with {@code edges}: it starts in DRAFT, ends in ARCHIVED, and has one policy per state. */
    static MachineOutline of(Set<StateName> cycleAllowed, TransitionOutline... edges) {
        return new MachineOutline(MACHINE, STATES, CATALOG, DocNames.DRAFT, Set.of(DocNames.ARCHIVED), cycleAllowed,
                List.of(edges), OutlineParts.policies(STATES), List.of());
    }
}
