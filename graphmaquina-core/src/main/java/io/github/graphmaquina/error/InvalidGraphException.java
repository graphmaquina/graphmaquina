package io.github.graphmaquina.error;

import io.github.graphmaquina.api.MachineKey;
import io.github.graphmaquina.diagnostic.DiagnosticCode;
import io.github.graphmaquina.internal.Subject;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.NonNull;

/**
 * build() of the DSL found problems, listed by code, then origin state, then identifier. {@code codes()} returns
 * their codes alone, in that order.
 */
public final class InvalidGraphException extends StateMachineException {

    /** One problem found while validating a graph: a stable code paired with a human-readable message. */
    public record Problem(@NonNull DiagnosticCode code, @NonNull String message) {
        public Problem {
            if (message.isBlank()) {
                throw new IllegalArgumentException("message must not be blank");
            }
        }
    }

    @Getter
    private final List<Problem> problems;

    public InvalidGraphException(MachineKey<?, ?, ?> key, List<Problem> problems) {
        super(describe(key, problems));
        this.problems = List.copyOf(problems);
    }

    public List<DiagnosticCode> codes() {
        List<DiagnosticCode> codes = new ArrayList<>();
        for (Problem problem : problems) {
            codes.add(problem.code());
        }
        return List.copyOf(codes);
    }

    private static String describe(@NonNull MachineKey<?, ?, ?> key, @NonNull List<Problem> problems) {
        StringBuilder text = new StringBuilder(Subject.graphOf(key) + " has " + problems.size() + " problem(s):");
        for (Problem problem : problems) {
            text.append("\n  [").append(problem.code()).append("] ").append(problem.message());
        }
        return text.toString();
    }
}
