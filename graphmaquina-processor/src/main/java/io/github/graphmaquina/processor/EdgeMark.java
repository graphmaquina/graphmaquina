package io.github.graphmaquina.processor;

import io.github.graphmaquina.name.TransitionName;
import io.github.graphmaquina.processor.model.TransitionModel;
import java.util.List;
import java.util.function.Predicate;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;

/** What an edge is marked with when no operation runs it. */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
enum EdgeMark {

    /** Only a check asks it. */
    GATE(TransitionModel::gate, ", which is a gate: "),
    /** Another system takes it. */
    EXTERNAL(TransitionModel::external, ", which is external: another system takes it, so no ");

    private final Predicate<TransitionModel> carried;
    private final String statement;

    /** Whether one of {@code edges} is of {@code identifier} and carries this mark. */
    boolean marks(List<TransitionModel> edges, TransitionName identifier) {
        for (TransitionModel edge : edges) {
            if (edge.transitionId().equals(identifier) && carried.test(edge)) {
                return true;
            }
        }
        return false;
    }

    /** A use of a marked identifier that {@code SG517} refuses. */
    @RequiredArgsConstructor(access = AccessLevel.PRIVATE)
    enum Misuse {
        CHECK_OF_EXTERNAL(EXTERNAL, "Check asks it"),
        OPERATION_OF_GATE(GATE, "no operation runs a gate; declare it on the facade and ask it with a Check"),
        OPERATION_OF_EXTERNAL(EXTERNAL, "operation runs it; declare it on the facade"),
        CHOICE_OF_GATE(GATE, "only a check asks a gate, so a Choice that runs names none; return ChoiceEligibility to"
                + " check it"),
        CHOICE_OF_EXTERNAL(EXTERNAL, "Choice names it");

        private final EdgeMark mark;
        private final String advice;

        /** Whether {@code edges} give {@code identifier} the mark this use is refused for. */
        boolean refuses(List<TransitionModel> edges, TransitionName identifier) {
            return mark.marks(edges, identifier);
        }

        /** Refuses the use, after the name of the identifier. */
        String describe() {
            return mark.statement + advice;
        }
    }
}
